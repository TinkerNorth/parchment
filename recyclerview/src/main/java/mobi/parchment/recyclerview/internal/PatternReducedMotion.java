// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.recyclerview.internal;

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
import androidx.annotation.RestrictTo;

/**
 * Zero-per-frame-IPC reduced-motion detector.
 *
 * <p>On API 26+, queries the O(1) process-local {@link ValueAnimator#areAnimatorsEnabled()} check
 * directly without touching {@link Settings.Global}. On API 21–25, caches the setting behind a
 * single attach-scoped {@link ContentObserver} registered against the application {@link
 * ContentResolver}.
 */
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public final class PatternReducedMotion {
    private ContentResolver mResolver;
    private Observer mObserver;
    private boolean mObserving;
    private boolean mCached;
    private boolean mReducedMotion;

    /** Creates a reduced-motion monitor initially detached from any host view. */
    public PatternReducedMotion() {}

    /**
     * Attaches to {@code host}, registering a single {@link ContentObserver} on API 21–25.
     *
     * @param host attached host view
     */
    public void attach(final View host) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O || host == null) {
            return;
        }
        detach();
        final Context context = host.getContext();
        final Context appContext =
                context != null && context.getApplicationContext() != null
                        ? context.getApplicationContext()
                        : context;
        if (appContext == null) {
            return;
        }
        try {
            mResolver = appContext.getContentResolver();
        } catch (final RuntimeException ignored) {
            mResolver = null;
        }
        if (mResolver == null) {
            return;
        }
        refreshLegacySetting();
        try {
            final Uri uri = Settings.Global.getUriFor(Settings.Global.ANIMATOR_DURATION_SCALE);
            if (uri != null) {
                final Looper main = Looper.getMainLooper();
                mObserver = new Observer(main != null ? new Handler(main) : null, this);
                mResolver.registerContentObserver(uri, false, mObserver);
                mObserving = true;
            }
        } catch (final RuntimeException ignored) {
            mObserving = false;
            mObserver = null;
        }
    }

    /** Detaches any registered API 21–25 {@link ContentObserver} and clears cached state. */
    public void detach() {
        if (mObserving && mResolver != null && mObserver != null) {
            try {
                mResolver.unregisterContentObserver(mObserver);
            } catch (final RuntimeException ignored) {
                // Ignore restricted or torn-down ContentResolver environments.
            }
        }
        mObserving = false;
        mObserver = null;
        mResolver = null;
        mCached = false;
    }

    /**
     * Returns whether system reduced motion (disabled animators) is active without performing
     * per-frame Binder IPC.
     *
     * @param host host view used only as a fallback resolver source when unattached on API 21–25
     * @return {@code true} when animators are disabled
     */
    public boolean isReducedMotion(final View host) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            return !Api26Animators.areAnimatorsEnabled();
        }
        if (mObserving && mCached) {
            return mReducedMotion;
        }
        if (mResolver != null) {
            refreshLegacySetting();
            return mReducedMotion;
        }
        if (host == null) {
            return false;
        }
        final Context context = host.getContext();
        if (context == null) {
            return false;
        }
        try {
            return readScaleReduced(context.getContentResolver());
        } catch (final RuntimeException ignored) {
            return false;
        }
    }

    void refreshLegacySetting() {
        if (mResolver == null) {
            mReducedMotion = false;
            mCached = false;
            return;
        }
        mReducedMotion = readScaleReduced(mResolver);
        mCached = true;
    }

    private static boolean readScaleReduced(final ContentResolver resolver) {
        if (resolver == null) {
            return false;
        }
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

    private static final class Observer extends ContentObserver {
        private final PatternReducedMotion mOwner;

        Observer(final Handler handler, final PatternReducedMotion owner) {
            super(handler);
            mOwner = owner;
        }

        @Override
        public void onChange(final boolean selfChange) {
            mOwner.refreshLegacySetting();
        }
    }
}
