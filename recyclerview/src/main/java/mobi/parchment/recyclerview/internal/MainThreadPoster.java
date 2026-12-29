// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.recyclerview.internal;

import android.os.Handler;
import android.os.Looper;
import androidx.annotation.RestrictTo;

/**
 * Injectable main-thread scheduler eliminating static {@link Handler} class-load initialization.
 */
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public interface MainThreadPoster {

    /**
     * Posts {@code action} to run on the main thread.
     *
     * @param action runnable to execute on the main looper
     */
    void post(Runnable action);

    /**
     * Creates a lazy instance-backed poster targeting {@link Looper#getMainLooper()}.
     *
     * @return main-thread poster that allocates its {@link Handler} on first use
     */
    static MainThreadPoster mainLooper() {
        return new LazyMainLooperPoster();
    }

    /** Instance-scoped lazy main-looper poster with zero static {@link Handler} fields. */
    final class LazyMainLooperPoster implements MainThreadPoster {
        private Handler mHandler;

        LazyMainLooperPoster() {}

        @Override
        public void post(final Runnable action) {
            if (action == null) return;
            Handler handler = mHandler;
            if (handler == null) {
                final Looper main = Looper.getMainLooper();
                if (main == null) {
                    action.run();
                    return;
                }
                handler = new Handler(main);
                mHandler = handler;
            }
            handler.post(action);
        }
    }
}
