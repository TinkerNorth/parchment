// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.host;

import android.view.View;
import android.view.ViewGroup;
import android.view.ViewStub;
import androidx.annotation.Nullable;
import mobi.parchment.sample.R;
import mobi.parchment.ui.widget.TvControllerHintBar;

/** Binds a single activity's controller legend and sound policy to the shared TV engine. */
final class SampleTvHost
        implements TvAudioEngine.Listener, TvControllerHintBar.OnSoundToggleListener {
    private final TvAudioEngine mAudio;
    @Nullable private ViewGroup mScaffold;
    @Nullable private TvControllerHintBar mBar;
    private boolean mCustomHint;
    private boolean mStarted;

    SampleTvHost(final TvAudioEngine audio) {
        mAudio = audio;
        mAudio.addListener(this);
    }

    TvAudioEngine audio() {
        return mAudio;
    }

    void attach(final ViewGroup scaffold, final boolean hideChrome) {
        mScaffold = scaffold;
        if (!hideChrome) {
            final ViewStub stub = scaffold.findViewById(R.id.sample_tv_hint);
            mBar = (TvControllerHintBar) stub.inflate();
            mBar.setOnSoundToggleListener(this);
            mBar.setHintText(scaffold.getResources().getText(R.string.tv_hint_default));
            TvMode.applyHorizontalOverscanPadding(mBar);
        }
        onAudioStateChanged();
    }

    void setHint(@Nullable final CharSequence text) {
        mCustomHint = true;
        if (mBar != null) {
            mBar.setHintText(text);
        }
    }

    void applyContentOverscan(final View content) {
        if (!mCustomHint) {
            TvMode.applyTopAndHorizontalOverscanPadding(content);
        }
    }

    boolean handleSoundKey(@Nullable final View focused, final int repeatCount) {
        if (focused != null && focused.onCheckIsTextEditor()) {
            return false;
        }
        if (repeatCount == 0) {
            onSoundToggle();
        }
        return true;
    }

    @Override
    public void onSoundToggle() {
        if (mScaffold == null) {
            return;
        }
        final boolean enabled = !mAudio.isUserEnabled();
        mAudio.setUserEnabled(enabled);
        if (enabled) {
            mAudio.playSelectChime();
        }
    }

    @Override
    public void onAudioStateChanged() {
        if (mBar != null) {
            mBar.renderSound(mAudio.isUserEnabled());
        }
        if (mScaffold != null) {
            applySoundPolicy(mScaffold);
        }
    }

    void applySoundPolicy(final View view) {
        setSystemSounds(view, !mAudio.isActive());
    }

    private static void setSystemSounds(final View view, final boolean enabled) {
        view.setSoundEffectsEnabled(enabled);
        if (view instanceof ViewGroup) {
            final ViewGroup group = (ViewGroup) view;
            for (int index = 0; index < group.getChildCount(); index++) {
                setSystemSounds(group.getChildAt(index), enabled);
            }
        }
    }

    void onStart() {
        if (!mStarted) {
            mStarted = true;
            mAudio.startScreen();
        }
    }

    void onResume() {
        mAudio.refreshSystemSetting();
    }

    void onStop() {
        if (mStarted) {
            mStarted = false;
            mAudio.stopScreen();
        }
    }

    void detach() {
        onStop();
        mAudio.removeListener(this);
        if (mBar != null) {
            mBar.setOnSoundToggleListener(null);
            mBar = null;
        }
        if (mScaffold != null) {
            setSystemSounds(mScaffold, true);
            mScaffold = null;
        }
    }
}
