// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import android.view.View;
import androidx.annotation.RestrictTo;

/** Connects optional companion hosts to {@link MediaForecastSubscription}. */
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public final class MediaForecastBridge {
    private MediaForecastBridge() {}

    /** Supplies scroll notifications and upcoming media candidates for a companion host. */
    public interface Source {
        /**
         * Registers scroll observation for the active forecast subscription.
         *
         * @param subscription subscription to notify when scroll direction or layout changes
         */
        void start(MediaForecastSubscription subscription);

        /** Unregisters scroll observation when the host detaches or the subscription closes. */
        void stop();

        /**
         * Returns the active adapter token used to detect adapter swaps.
         *
         * @return current adapter instance, or {@code null} when none is attached
         */
        Object adapter();

        /**
         * Collects upcoming media targets in the given physical scroll direction.
         *
         * @param physicalDirection signed physical scroll direction ({@code -1}, {@code 0}, or
         *     {@code 1})
         * @param sink subscription receiving candidate offers through {@link
         *     MediaForecastBridge#offer(MediaForecastSubscription, int, long, int, int)}
         * @return {@code true} when collection completed against a consistent host snapshot
         */
        boolean collect(int physicalDirection, MediaForecastSubscription sink);
    }

    /**
     * Starts forecasting upcoming stable media targets for a companion host.
     *
     * @param host collection view being observed
     * @param source companion host source providing scroll events and candidates
     * @param listener listener notified when media targets are requested or cancelled
     * @return active subscription that must be closed to cancel speculative work
     */
    public static MediaForecastSubscription observe(
            final View host, final Source source, final OnUpcomingMediaListener listener) {
        return MediaForecastSubscription.observe(host, new SourceAdapter(source), listener);
    }

    /**
     * Schedules a forecast refresh after host movement or layout changes.
     *
     * @param subscription active forecast subscription
     * @param physicalDirection signed physical scroll delta or direction
     */
    public static void changed(
            final MediaForecastSubscription subscription, final int physicalDirection) {
        subscription.changed(physicalDirection);
    }

    /**
     * Offers one upcoming media candidate to an active collection pass.
     *
     * @param sink active forecast subscription collecting targets
     * @param position adapter position of the upcoming item
     * @param id stable item ID of the upcoming item
     * @param width target width in pixels
     * @param height target height in pixels
     */
    public static void offer(
            final MediaForecastSubscription sink,
            final int position,
            final long id,
            final int width,
            final int height) {
        sink.offer(position, id, width, height);
    }

    private static final class SourceAdapter implements MediaForecastSubscription.Source {
        private final Source mDelegate;

        SourceAdapter(final Source delegate) {
            mDelegate = delegate;
        }

        @Override
        public void start(final MediaForecastSubscription subscription) {
            mDelegate.start(subscription);
        }

        @Override
        public void stop() {
            mDelegate.stop();
        }

        @Override
        public Object adapter() {
            return mDelegate.adapter();
        }

        @Override
        public boolean collect(final int physicalDirection, final MediaForecastSubscription sink) {
            return mDelegate.collect(physicalDirection, sink);
        }
    }
}
