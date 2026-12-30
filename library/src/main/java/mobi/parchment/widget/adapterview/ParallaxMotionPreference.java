// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import android.content.ContentResolver;
import android.database.ContentObserver;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.view.View;
import java.lang.ref.WeakReference;

final class ParallaxMotionPreference extends ContentObserver {
    private final WeakReference<View> mHostRef;
    private final ContentResolver mResolver;
    private boolean mEnabled;
    private boolean mObserving;

    ParallaxMotionPreference(final View host) {
        super(new Handler(Looper.getMainLooper()));
        mHostRef = host != null ? new WeakReference<>(host) : null;
        mResolver =
                MotionSettings.contentResolver(
                        MotionSettings.applicationContext(host == null ? null : host.getContext()));
        mEnabled = enabledBySystem();
    }

    void observe() {
        if (!mObserving && mResolver != null) {
            try {
                final Uri uri = Settings.Global.getUriFor(Settings.Global.ANIMATOR_DURATION_SCALE);
                if (uri != null) {
                    mResolver.registerContentObserver(uri, false, this);
                    mObserving = true;
                }
            } catch (final RuntimeException ignored) {
                // Ignore restricted ContentResolver environments (e.g. preview or custom Context).
            }
        }
        onChange(false);
    }

    void stop() {
        if (!mObserving || mResolver == null) {
            return;
        }
        mObserving = false;
        try {
            mResolver.unregisterContentObserver(this);
        } catch (final RuntimeException ignored) {
            // Ignore if observer registration was skipped or resolver is unavailable.
        }
    }

    boolean isEnabled() {
        return mEnabled && !MotionSettings.isAnimatorGloballyDisabled();
    }

    boolean isReducedMotion() {
        return MotionSettings.isReducedMotion(mResolver);
    }

    @Override
    public void onChange(final boolean selfChange) {
        final boolean enabled = enabledBySystem();
        if (enabled == mEnabled) return;
        mEnabled = enabled;
        final View host = mHostRef != null ? mHostRef.get() : null;
        if (host != null) {
            host.requestLayout();
        }
    }

    private boolean enabledBySystem() {
        return !MotionSettings.isReducedMotion(mResolver);
    }
}
