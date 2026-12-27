// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import android.view.View;
import android.view.ViewGroup;
import androidx.annotation.RestrictTo;

/** Connects optional companion hosts to {@link TileExposureSubscription}. */
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public final class TileExposureBridge {
    private TileExposureBridge() {}

    /** Supplies attached child geometry, adapter identity, and lifecycle hooks for exposure. */
    public interface Source {
        /**
         * Returns the active adapter token used to detect adapter swaps.
         *
         * @return current adapter instance, or {@code null} when none is attached
         */
        Object adapter();

        /**
         * Returns a monotonically changing revision incremented on structural adapter updates.
         *
         * @return current adapter revision counter
         */
        long revision();

        /**
         * Reports whether the host layout is settled and safe to measure for exposure.
         *
         * @return {@code true} when attached child bounds are committed
         */
        boolean ready();

        /**
         * Returns the currently pinned header view that occludes underlying tiles, if any.
         *
         * @return pinned header view, or {@code null} when no header is pinned
         */
        View pinned();

        /**
         * Resolves the adapter position represented by an attached child view.
         *
         * @param child attached host child view
         * @return adapter position, or a negative value when unavailable
         */
        int position(View child);

        /**
         * Resolves the stable item ID for an attached child view when stable IDs are enabled.
         *
         * @param child attached host child view
         * @return stable item ID, or {@code null} when the adapter has no stable IDs
         */
        Long stableId(View child);

        /**
         * Reports whether this source implements the primitive {@link #hasStableIds()} and {@link
         * #stableIdValue(View)} fast path without per-tile {@link Long} boxing.
         *
         * @return {@code true} to read primitive stable IDs instead of calling {@link
         *     #stableId(View)}
         */
        default boolean supportsPrimitiveStableIds() {
            return false;
        }

        /**
         * Reports whether the active adapter provides stable item IDs when {@link
         * #supportsPrimitiveStableIds()} is {@code true}.
         *
         * @return {@code true} if tiles carry stable item IDs
         */
        default boolean hasStableIds() {
            return false;
        }

        /**
         * Resolves the primitive stable item ID for an attached child view when {@link
         * #hasStableIds()} is {@code true}.
         *
         * @param child attached host child view
         * @return primitive stable item ID
         */
        default long stableIdValue(final View child) {
            final Long id = stableId(child);
            return id == null ? 0L : id.longValue();
        }

        /**
         * Returns the content view whose bounds represent the tile for visibility clipping.
         *
         * @param child attached host child view
         * @return content view to measure, or {@code null} to skip the child
         */
        View content(View child);

        /** Releases any adapter observers or resources held while the host was attached. */
        void release();
    }

    /**
     * Starts observing continuous tile visibility on a companion collection host.
     *
     * @param host collection container hosting the tiles
     * @param source bridge source exposing host layout and adapter metadata
     * @param minimumFraction minimum visible area fraction in {@code [0, 1]}
     * @param dwellMillis minimum continuous dwell time in milliseconds, nonnegative
     * @param listener callback notified on tile entry and exit transitions
     * @return active subscription that must be closed to stop observation
     */
    public static TileExposureSubscription observe(
            final ViewGroup host,
            final Source source,
            final double minimumFraction,
            final long dwellMillis,
            final OnTileExposureListener listener) {
        return TileExposureSubscription.observe(
                host, new SourceAdapter(source), minimumFraction, dwellMillis, listener);
    }

    private static final class SourceAdapter implements TileExposureSubscription.Source {
        private final Source mDelegate;

        SourceAdapter(final Source delegate) {
            mDelegate = delegate;
        }

        @Override
        public Object adapter() {
            return mDelegate.adapter();
        }

        @Override
        public long revision() {
            return mDelegate.revision();
        }

        @Override
        public boolean ready() {
            return mDelegate.ready();
        }

        @Override
        public View pinned() {
            return mDelegate.pinned();
        }

        @Override
        public int position(final View child) {
            return mDelegate.position(child);
        }

        @Override
        public Long stableId(final View child) {
            return mDelegate.stableId(child);
        }

        @Override
        public boolean supportsPrimitiveStableIds() {
            return mDelegate.supportsPrimitiveStableIds();
        }

        @Override
        public boolean hasStableIds() {
            return mDelegate.hasStableIds();
        }

        @Override
        public long stableIdValue(final View child) {
            return mDelegate.stableIdValue(child);
        }

        @Override
        public View content(final View child) {
            return mDelegate.content(child);
        }

        @Override
        public void release() {
            mDelegate.release();
        }
    }
}
