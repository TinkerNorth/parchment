// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import android.animation.ValueAnimator;
import android.content.ContentResolver;
import android.content.Context;
import android.database.ContentObserver;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.view.View;
import androidx.annotation.RequiresApi;

final class ParallaxMotionPreference extends ContentObserver {
    private final View mHost;
    private final ContentResolver mResolver;
    private boolean mEnabled;

    ParallaxMotionPreference(final View host) {
        super(new Handler(Looper.getMainLooper()));
        mHost = host;
        final Context context = host != null ? host.getContext() : null;
        mResolver = context != null ? context.getContentResolver() : null;
        mEnabled = enabledBySystem();
    }

    void observe() {
        if (mResolver != null) {
            final Uri uri = Settings.Global.getUriFor(Settings.Global.ANIMATOR_DURATION_SCALE);
            if (uri != null) {
                mResolver.registerContentObserver(uri, false, this);
            }
        }
        onChange(false);
    }

    void stop() {
        if (mResolver != null) {
            mResolver.unregisterContentObserver(this);
        }
    }

    boolean isEnabled() {
        return mEnabled
                && (Build.VERSION.SDK_INT < Build.VERSION_CODES.O
                        || Api26Animators.areAnimatorsEnabled());
    }

    boolean isReducedMotion() {
        return !enabledBySystem();
    }

    @Override
    public void onChange(final boolean selfChange) {
        final boolean enabled = enabledBySystem();
        if (enabled == mEnabled) return;
        mEnabled = enabled;
        if (mHost != null) {
            mHost.requestLayout();
        }
    }

    private boolean enabledBySystem() {
        if (mResolver != null
                && Settings.Global.getFloat(mResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f)
                        <= 0f) {
            return false;
        }
        return Build.VERSION.SDK_INT < Build.VERSION_CODES.O
                || Api26Animators.areAnimatorsEnabled();
    }

    @RequiresApi(Build.VERSION_CODES.O)
    private static final class Api26Animators {
        private Api26Animators() {}

        static boolean areAnimatorsEnabled() {
            return ValueAnimator.areAnimatorsEnabled();
        }
    }
}
