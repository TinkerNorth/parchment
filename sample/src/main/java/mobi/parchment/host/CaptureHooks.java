// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.host;

import android.app.Activity;
import android.view.View;
import androidx.annotation.MainThread;
import androidx.annotation.Nullable;
import java.lang.reflect.Method;
import mobi.parchment.sample.BuildConfig;
import mobi.parchment.widget.adapterview.AbstractAdapterView;
import mobi.parchment.widget.adapterview.CardDeckTouchController;

/**
 * Debug-only capture hook bridge. In release builds {@link BuildConfig#DEBUG} is a compile-time
 * {@code false} constant so R8 eliminates all debug capture references completely without requiring
 * a {@code src/release/} source set.
 */
public final class CaptureHooks {
    private static final String DEBUG_HARNESS_CLASS = "mobi.parchment.host.CaptureWalkHarness";

    @Nullable private static Driver sDriver;
    private static boolean sInstallAttempted;

    @MainThread
    public interface Session {
        void close();
    }

    interface Driver {
        boolean shouldHideChrome(Activity activity);

        @Nullable
        Session attachScroll(
                Activity activity,
                View stage,
                @Nullable AbstractAdapterView<?, ?> scroller,
                int... chromeViewIds);

        @Nullable
        Session attachSpatial(
                Activity activity,
                View stage,
                @Nullable AbstractAdapterView<?, ?> scroller,
                @Nullable CardDeckTouchController deckController,
                boolean isCardDeck,
                int... chromeViewIds);
    }

    private CaptureHooks() {}

    static synchronized void setDriver(@Nullable final Driver driver) {
        sDriver = driver;
    }

    public static boolean shouldHideChrome(final Activity activity) {
        if (!BuildConfig.DEBUG) {
            return false;
        }
        final Driver driver = resolveDriver();
        return driver != null && driver.shouldHideChrome(activity);
    }

    @Nullable
    public static Session attachScroll(
            final Activity activity,
            final View stage,
            @Nullable final AbstractAdapterView<?, ?> scroller,
            final int... chromeViewIds) {
        if (!BuildConfig.DEBUG) {
            return null;
        }
        final Driver driver = resolveDriver();
        return driver != null
                ? driver.attachScroll(activity, stage, scroller, chromeViewIds)
                : null;
    }

    @Nullable
    public static Session attachSpatial(
            final Activity activity,
            final View stage,
            @Nullable final AbstractAdapterView<?, ?> scroller,
            @Nullable final CardDeckTouchController deckController,
            final boolean isCardDeck,
            final int... chromeViewIds) {
        if (!BuildConfig.DEBUG) {
            return null;
        }
        final Driver driver = resolveDriver();
        return driver != null
                ? driver.attachSpatial(
                        activity, stage, scroller, deckController, isCardDeck, chromeViewIds)
                : null;
    }

    @Nullable
    private static synchronized Driver resolveDriver() {
        final Driver driver = sDriver;
        if (driver != null || sInstallAttempted) {
            return driver;
        }
        sInstallAttempted = true;
        try {
            final Class<?> harness = Class.forName(DEBUG_HARNESS_CLASS);
            final Method install = harness.getDeclaredMethod("install");
            install.invoke(null);
        } catch (final ReflectiveOperationException ignored) {
            // Debug harness absent on classpath.
        }
        return sDriver;
    }
}
