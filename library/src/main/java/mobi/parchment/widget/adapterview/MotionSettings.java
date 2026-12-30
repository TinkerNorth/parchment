// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import android.animation.ValueAnimator;
import android.content.ContentResolver;
import android.content.Context;
import android.os.Build;
import android.provider.Settings;
import androidx.annotation.RequiresApi;

/** Stateless motion checks shared by one-shot readers and lifecycle-bound observers. */
final class MotionSettings {
    private MotionSettings() {}

    static Context applicationContext(final Context context) {
        final Context app = context == null ? null : context.getApplicationContext();
        return app != null ? app : context;
    }

    static ContentResolver contentResolver(final Context context) {
        try {
            return context == null ? null : context.getContentResolver();
        } catch (final RuntimeException ignored) {
            // Preview and restricted contexts may have no access to system settings.
            return null;
        }
    }

    /** Checks the process-local override without reading settings on every frame. */
    static boolean isAnimatorGloballyDisabled() {
        return Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                && !Api26Animators.areAnimatorsEnabled();
    }

    static boolean isSystemReducedMotion(final Context context) {
        return isReducedMotion(contentResolver(context));
    }

    static boolean isReducedMotion(final ContentResolver resolver) {
        if (isAnimatorGloballyDisabled()) return true;
        if (resolver == null) return false;
        try {
            final float scale =
                    Settings.Global.getFloat(resolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f);
            return !Float.isFinite(scale) || scale <= 0f;
        } catch (final RuntimeException ignored) {
            return false;
        }
    }

    @RequiresApi(Build.VERSION_CODES.O)
    private static final class Api26Animators {
        private Api26Animators() {}

        static boolean areAnimatorsEnabled() {
            return ValueAnimator.areAnimatorsEnabled();
        }
    }
}
