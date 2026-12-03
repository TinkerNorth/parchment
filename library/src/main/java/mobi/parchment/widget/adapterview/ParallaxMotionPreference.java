// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import android.content.ContentResolver;
import android.database.ContentObserver;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.view.View;

final class ParallaxMotionPreference extends ContentObserver {
    private final View mHost;
    private final ContentResolver mResolver;
    private boolean mEnabled;

    ParallaxMotionPreference(final View host) {
        super(new Handler(Looper.getMainLooper()));
        mHost = host;
        mResolver = host.getContext().getContentResolver();
        mEnabled = enabledBySystem();
    }

    void observe() {
        mResolver.registerContentObserver(
                Settings.Global.getUriFor(Settings.Global.ANIMATOR_DURATION_SCALE), false, this);
        onChange(false);
    }

    void stop() {
        mResolver.unregisterContentObserver(this);
    }

    boolean isEnabled() {
        return mEnabled;
    }

    @Override
    public void onChange(final boolean selfChange) {
        final boolean enabled = enabledBySystem();
        if (enabled == mEnabled) return;
        mEnabled = enabled;
        mHost.requestLayout();
    }

    private boolean enabledBySystem() {
        return Settings.Global.getFloat(mResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f)
                > 0f;
    }
}
