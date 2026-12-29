// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment;

import android.content.Context;
import android.content.SharedPreferences;
import android.media.AudioAttributes;
import android.media.SoundPool;
import android.os.SystemClock;
import android.provider.Settings;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.view.ViewTreeObserver;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;
import mobi.parchment.sample.R;

/**
 * Low-latency Android TV earcon player backed by {@link SoundPool} with {@link
 * AudioAttributes#USAGE_ASSISTANCE_SONIFICATION} and zero audio focus theft.
 *
 * <p>Sound playback honors three independent gates:
 *
 * <ol>
 *   <li>User preference ({@code tv_sound_enabled}, persisted in {@link SharedPreferences}).
 *   <li>System setting {@link Settings.System#SOUND_EFFECTS_ENABLED} (refreshed on resume).
 *   <li>Foreground activity lifecycle ({@link #onStart()} / {@link #onStop()}).
 * </ol>
 */
public final class TvAudioFeedback {
    static final String PREFS_NAME = "parchment_tv_prefs";
    static final String KEY_SOUND_ENABLED = "tv_sound_enabled";

    private static final int MAX_STREAMS = 4;
    private static final long FOCUS_TICK_COOLDOWN_MS = 55L;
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

    interface OnStateChangedListener {
        void onAudioStateChanged();
    }

    private final Context mAppContext;
    private final SharedPreferences mPrefs;
    private final boolean mDefaultEnabled;
    private final AudioAttributes mAudioAttributes;
    private final int[] mSoundIds = new int[SOUND_COUNT];
    private final boolean[] mLoaded = new boolean[SOUND_COUNT];
    private final List<View> mManagedSystemSoundViews = new ArrayList<>();
    private final List<FocusTickHost> mFocusTickHosts = new ArrayList<>();
    @Nullable private SoundPool mSoundPool;
    @Nullable private OnStateChangedListener mListener;

    private boolean mUserEnabled;
    private boolean mSystemSoundEffectsEnabled;
    private boolean mStarted = true;
    private boolean mReleased;
    private long mLastFocusTickMs;
    private int mPlayCountForTest;

    public TvAudioFeedback(@NonNull final Context context) {
        mAppContext = context.getApplicationContext();
        mPrefs = mAppContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        mDefaultEnabled = TvMode.isTelevision(context);
        mUserEnabled = mPrefs.getBoolean(KEY_SOUND_ENABLED, mDefaultEnabled);
        mSystemSoundEffectsEnabled = readSystemSoundEffectsEnabled(mAppContext);
        mAudioAttributes =
                new AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build();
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

    public void setOnStateChangedListener(@Nullable final OnStateChangedListener listener) {
        mListener = listener;
    }

    /** Registers root views whose system click sounds are managed by this TV audio controller. */
    public void manageSystemSoundSuppression(@NonNull final View... views) {
        for (int index = 0; index < views.length; index++) {
            final View view = views[index];
            if (view != null && !mManagedSystemSoundViews.contains(view)) {
                mManagedSystemSoundViews.add(view);
            }
        }
        syncSystemSoundSuppression();
    }

    /**
     * Suppresses system click sounds on {@code views} and plays {@link #playFocusTick()} whenever
     * D-pad focus moves into or between items inside those views.
     */
    public void manageNavigationAudio(@NonNull final View... views) {
        manageSystemSoundSuppression(views);
        if (mReleased) {
            return;
        }
        for (int index = 0; index < views.length; index++) {
            final View view = views[index];
            if (view != null && findFocusTickHost(view) == null) {
                mFocusTickHosts.add(new FocusTickHost(this, view));
            }
        }
    }

    /** Unregisters {@code view}, detaching any focus-tick listener and restoring system sounds. */
    public void unmanageSystemSoundSuppression(@Nullable final View view) {
        if (view == null) {
            return;
        }
        if (mManagedSystemSoundViews.remove(view)) {
            applySystemSoundEnabled(view, true);
        }
        for (int index = mFocusTickHosts.size() - 1; index >= 0; index--) {
            final FocusTickHost host = mFocusTickHosts.get(index);
            if (host.mHost == view) {
                host.close();
                mFocusTickHosts.remove(index);
            }
        }
    }

    public void onStart() {
        mStarted = true;
        if (mSoundPool != null && !mReleased) {
            mSoundPool.autoResume();
        }
    }

    public void onResume() {
        mUserEnabled = mPrefs.getBoolean(KEY_SOUND_ENABLED, mDefaultEnabled);
        mSystemSoundEffectsEnabled = readSystemSoundEffectsEnabled(mAppContext);
        syncSystemSoundSuppression();
        notifyListener();
    }

    public void onStop() {
        mStarted = false;
        if (mSoundPool != null && !mReleased) {
            mSoundPool.autoPause();
        }
    }

    public void release() {
        if (mReleased) {
            return;
        }
        mReleased = true;
        mStarted = false;
        if (mSoundPool != null) {
            mSoundPool.setOnLoadCompleteListener(null);
            mSoundPool.release();
            mSoundPool = null;
        }
        for (int index = 0; index < mFocusTickHosts.size(); index++) {
            mFocusTickHosts.get(index).close();
        }
        mFocusTickHosts.clear();
        for (int index = 0; index < mManagedSystemSoundViews.size(); index++) {
            applySystemSoundEnabled(mManagedSystemSoundViews.get(index), true);
        }
        mManagedSystemSoundViews.clear();
    }

    public boolean shouldSuppressSystemSounds() {
        return !mReleased;
    }

    public boolean isUserEnabled() {
        return mUserEnabled;
    }

    public boolean isSystemSoundEffectsEnabled() {
        return mSystemSoundEffectsEnabled;
    }

    public boolean isActive() {
        return !mReleased && mUserEnabled && mSystemSoundEffectsEnabled;
    }

    public boolean isReleased() {
        return mReleased;
    }

    @NonNull
    public AudioAttributes getAudioAttributes() {
        return mAudioAttributes;
    }

    public void setUserEnabled(final boolean enabled) {
        if (mUserEnabled == enabled) {
            return;
        }
        mUserEnabled = enabled;
        mPrefs.edit().putBoolean(KEY_SOUND_ENABLED, enabled).apply();
        syncSystemSoundSuppression();
        notifyListener();
    }

    public boolean toggleUserEnabled() {
        setUserEnabled(!mUserEnabled);
        return mUserEnabled;
    }

    public void playFocusTick() {
        final long now = SystemClock.uptimeMillis();
        if (now - mLastFocusTickMs < FOCUS_TICK_COOLDOWN_MS) {
            return;
        }
        if (playInternal(SOUND_FOCUS_TICK, FOCUS_TICK_VOLUME)) {
            mLastFocusTickMs = now;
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

    int getPlayCountForTest() {
        return mPlayCountForTest;
    }

    int managedViewCountForTest() {
        return mManagedSystemSoundViews.size();
    }

    int focusTickHostCountForTest() {
        return mFocusTickHosts.size();
    }

    void markAllLoadedForTest() {
        for (int index = 0; index < SOUND_COUNT; index++) {
            mLoaded[index] = true;
        }
    }

    private boolean playInternal(final int slot, final float volume) {
        if (!isActive() || !mStarted || mSoundPool == null || !mLoaded[slot]) {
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

    private void syncSystemSoundSuppression() {
        final boolean systemSoundsOn = !shouldSuppressSystemSounds();
        for (int index = 0; index < mManagedSystemSoundViews.size(); index++) {
            applySystemSoundEnabled(mManagedSystemSoundViews.get(index), systemSoundsOn);
        }
    }

    @Nullable
    private FocusTickHost findFocusTickHost(final View view) {
        for (int index = 0; index < mFocusTickHosts.size(); index++) {
            final FocusTickHost host = mFocusTickHosts.get(index);
            if (host.mHost == view) {
                return host;
            }
        }
        return null;
    }

    private static boolean isDescendantOf(final View view, final View ancestor) {
        View current = view;
        while (current != null) {
            if (current == ancestor) {
                return true;
            }
            final ViewParent parent = current.getParent();
            current = parent instanceof View ? (View) parent : null;
        }
        return false;
    }

    private void notifyListener() {
        if (mListener != null) {
            mListener.onAudioStateChanged();
        }
    }

    private static void applySystemSoundEnabled(final View view, final boolean enabled) {
        view.setSoundEffectsEnabled(enabled);
        if (view instanceof ViewGroup) {
            final ViewGroup group = (ViewGroup) view;
            final int count = group.getChildCount();
            for (int index = 0; index < count; index++) {
                applySystemSoundEnabled(group.getChildAt(index), enabled);
            }
        }
    }

    private static boolean readSystemSoundEffectsEnabled(final Context context) {
        return Settings.System.getInt(
                        context.getContentResolver(), Settings.System.SOUND_EFFECTS_ENABLED, 1)
                != 0;
    }

    private static final class LoadCompleteListener implements SoundPool.OnLoadCompleteListener {
        private final TvAudioFeedback mOwner;

        private LoadCompleteListener(final TvAudioFeedback owner) {
            mOwner = owner;
        }

        @Override
        public void onLoadComplete(
                final SoundPool soundPool, final int sampleId, final int status) {
            mOwner.onSoundLoaded(sampleId, status);
        }
    }

    private static final class FocusTickHost
            implements View.OnAttachStateChangeListener,
                    ViewTreeObserver.OnGlobalFocusChangeListener {
        private final TvAudioFeedback mOwner;
        private final View mHost;
        @Nullable private ViewTreeObserver mObservedTree;
        private boolean mClosed;

        private FocusTickHost(final TvAudioFeedback owner, final View host) {
            mOwner = owner;
            mHost = host;
            mHost.addOnAttachStateChangeListener(this);
            if (mHost.isAttachedToWindow()) {
                attachObserver();
            }
        }

        private void attachObserver() {
            removeObserver();
            final ViewTreeObserver tree = mHost.getViewTreeObserver();
            if (tree.isAlive()) {
                mObservedTree = tree;
                tree.addOnGlobalFocusChangeListener(this);
            }
        }

        private void removeObserver() {
            if (mObservedTree != null && mObservedTree.isAlive()) {
                mObservedTree.removeOnGlobalFocusChangeListener(this);
            }
            final ViewTreeObserver hostTree = mHost.getViewTreeObserver();
            if (hostTree != mObservedTree && hostTree.isAlive()) {
                hostTree.removeOnGlobalFocusChangeListener(this);
            }
            mObservedTree = null;
        }

        void close() {
            if (mClosed) {
                return;
            }
            mClosed = true;
            removeObserver();
            mHost.removeOnAttachStateChangeListener(this);
        }

        @Override
        public void onViewAttachedToWindow(final View view) {
            if (!mClosed) {
                attachObserver();
            }
        }

        @Override
        public void onViewDetachedFromWindow(final View view) {
            removeObserver();
        }

        @Override
        public void onGlobalFocusChanged(final View oldFocus, final View newFocus) {
            if (mClosed || oldFocus == null || newFocus == null || oldFocus == newFocus) {
                return;
            }
            if (isDescendantOf(newFocus, mHost)) {
                mOwner.playFocusTick();
            }
        }
    }
}
