// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import android.content.ContentResolver;
import android.content.Context;
import android.database.ContentObserver;
import android.net.Uri;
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
        final Context context = host != null ? host.getContext() : null;
        ContentResolver resolver = null;
        if (context != null) {
            try {
                resolver = context.getContentResolver();
            } catch (final RuntimeException ignored) {
                resolver = null;
            }
        }
        mResolver = resolver;
        mEnabled = enabledBySystem();
    }

    void observe() {
        if (mResolver != null) {
            try {
                final Uri uri = Settings.Global.getUriFor(Settings.Global.ANIMATOR_DURATION_SCALE);
                if (uri != null) {
                    mResolver.registerContentObserver(uri, false, this);
                }
            } catch (final RuntimeException ignored) {
                // Ignore restricted ContentResolver environments (e.g. preview or custom Context).
            }
        }
        onChange(false);
    }

    void stop() {
        if (mResolver != null) {
            try {
                mResolver.unregisterContentObserver(this);
            } catch (final RuntimeException ignored) {
                // Ignore if observer registration was skipped or resolver is unavailable.
            }
        }
    }

    boolean isEnabled() {
        return mEnabled && !ItemMotionPose.isAnimatorGloballyDisabled();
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
        if (mResolver != null) {
            try {
                final float scale =
                        Settings.Global.getFloat(
                                mResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f);
                if (!Float.isFinite(scale) || scale <= 0f) {
                    return false;
                }
            } catch (final RuntimeException ignored) {
                // Fall back to ValueAnimator.areAnimatorsEnabled() when settings access fails.
            }
        }
        return !ItemMotionPose.isAnimatorGloballyDisabled();
    }
}
