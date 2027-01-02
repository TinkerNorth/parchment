// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.recyclerview.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.content.ContentResolver;
import android.content.Context;
import android.content.ContextWrapper;
import android.database.ContentObserver;
import android.net.Uri;
import android.os.Build;
import android.os.Looper;
import android.provider.Settings;
import android.view.View;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
public final class PatternReducedMotionTest {

    @Test
    public void api26AndAboveQueriesAnimatorsWithoutRegisteringObserver() {
        final Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        final View view = new View(activity);
        final PatternReducedMotion motion = new PatternReducedMotion();

        motion.attach(null);
        motion.attach(view);
        assertThat(motion.isReducedMotion(view)).isFalse();
        motion.detach();
    }

    @Test
    @Config(sdk = Build.VERSION_CODES.N_MR1)
    public void api25ContentObserverCachesAndUpdatesReducedMotionSetting() {
        final Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        final ContentResolver resolver = activity.getContentResolver();
        final Uri uri = Settings.Global.getUriFor(Settings.Global.ANIMATOR_DURATION_SCALE);
        Settings.Global.putFloat(resolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f);

        final View host = new View(activity);
        final PatternReducedMotion motion = new PatternReducedMotion();
        motion.attach(host);
        assertThat(motion.isReducedMotion(host)).isFalse();

        // Update setting to 0 and notify the registered observer.
        Settings.Global.putFloat(resolver, Settings.Global.ANIMATOR_DURATION_SCALE, 0f);
        for (final ContentObserver observer : shadowOf(resolver).getContentObservers(uri)) {
            observer.onChange(false);
        }
        assertThat(motion.isReducedMotion(host)).isTrue();

        // Non-finite scale is also treated as reduced motion.
        Settings.Global.putString(resolver, Settings.Global.ANIMATOR_DURATION_SCALE, "NaN");
        for (final ContentObserver observer : shadowOf(resolver).getContentObservers(uri)) {
            observer.onChange(false);
        }
        assertThat(motion.isReducedMotion(host)).isTrue();

        // Restore scale to 1f, re-attach (which detaches previous observer), then detach cleanly.
        Settings.Global.putFloat(resolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f);
        motion.attach(host);
        assertThat(motion.isReducedMotion(host)).isFalse();
        motion.detach();
        motion.detach();
    }

    @Test
    @Config(sdk = Build.VERSION_CODES.N_MR1)
    public void api25HandlesFallbacksNullContextsAndThrowingResolversGracefully() {
        final Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        final ContentResolver realResolver = activity.getContentResolver();
        final PatternReducedMotion motion = new PatternReducedMotion();

        // Null host attach / query and refresh with null resolver.
        motion.attach(null);
        motion.refreshLegacySetting();
        assertThat(motion.isReducedMotion(null)).isFalse();

        // Unattached host with scale 0 falls back to direct readScaleReduced.
        Settings.Global.putFloat(realResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 0f);
        assertThat(motion.isReducedMotion(new View(activity))).isTrue();
        Settings.Global.putFloat(realResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f);

        // Context returning null ApplicationContext falls back to itself.
        final Context noAppContext =
                new ContextWrapper(activity) {
                    @Override
                    public Context getApplicationContext() {
                        return null;
                    }
                };
        motion.attach(new View(noAppContext));
        assertThat(motion.isReducedMotion(null)).isFalse();
        motion.detach();

        // Context returning null ContentResolver.
        final Context nullResolverContext =
                new ContextWrapper(activity) {
                    @Override
                    public Context getApplicationContext() {
                        return this;
                    }

                    @Override
                    public ContentResolver getContentResolver() {
                        return null;
                    }
                };
        final View nullResolverView = new View(nullResolverContext);
        motion.attach(nullResolverView);
        assertThat(motion.isReducedMotion(nullResolverView)).isFalse();

        // Context whose getContentResolver() throws SecurityException.
        final Context throwingResolverContext =
                new ContextWrapper(activity) {
                    @Override
                    public Context getApplicationContext() {
                        return this;
                    }

                    @Override
                    public ContentResolver getContentResolver() {
                        throw new SecurityException("restricted");
                    }
                };
        final View throwingView = new View(throwingResolverContext);
        motion.attach(throwingView);
        assertThat(motion.isReducedMotion(throwingView)).isFalse();
        motion.detach();
    }

    @Test
    public void lazyMainLooperPosterHandlesNullAndRepeatedPosts() {
        final MainThreadPoster poster = MainThreadPoster.mainLooper();
        poster.post(null);
        final int[] count = new int[1];
        poster.post(() -> count[0]++);
        poster.post(() -> count[0]++);
        shadowOf(Looper.getMainLooper()).idle();
        assertThat(count[0]).isEqualTo(2);
    }
}
