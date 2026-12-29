// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.domain.tv;

/** Combines per-application preferences, system sound settings and visible screen ownership. */
public final class TvAudioPolicy {
    private static final long FOCUS_TICK_COOLDOWN_MS = 55L;

    private boolean mUserEnabled;
    private boolean mSystemEnabled;
    private int mStartedScreens;
    private long mLastTickMs = -FOCUS_TICK_COOLDOWN_MS;

    public TvAudioPolicy(final boolean userEnabled, final boolean systemEnabled) {
        mUserEnabled = userEnabled;
        mSystemEnabled = systemEnabled;
    }

    public void setUserEnabled(final boolean enabled) {
        mUserEnabled = enabled;
    }

    public void setSystemEnabled(final boolean enabled) {
        mSystemEnabled = enabled;
    }

    public boolean isUserEnabled() {
        return mUserEnabled;
    }

    public boolean isSystemEnabled() {
        return mSystemEnabled;
    }

    public boolean isActive() {
        return mUserEnabled && mSystemEnabled && mStartedScreens > 0;
    }

    public void startScreen() {
        mStartedScreens++;
    }

    public void stopScreen() {
        mStartedScreens--;
    }

    public boolean canTick(final long now) {
        return isActive() && now - mLastTickMs >= FOCUS_TICK_COOLDOWN_MS;
    }

    public void recordTick(final long now) {
        mLastTickMs = now;
    }
}
