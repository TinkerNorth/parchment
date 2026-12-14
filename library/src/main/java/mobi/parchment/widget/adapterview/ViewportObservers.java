// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import android.os.Handler;
import android.os.Looper;
import android.view.View;
import androidx.annotation.RestrictTo;
import java.lang.ref.WeakReference;
import java.util.Arrays;

/** Shared delivery outside the host's layout and recycling pass. */
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public final class ViewportObservers implements Runnable {
    /** Supplies the latest committed viewport snapshot for observer delivery. */
    public interface Source {
        /**
         * Returns the host's current committed viewport geometry and motion state.
         *
         * @return immutable snapshot of the current viewport
         */
        ViewportState getViewportState();
    }

    private final Source mSource;
    private final Handler mMain = new Handler(Looper.getMainLooper());
    private Entry[] mEntries = {};
    private WeakReference<View> mHost = new WeakReference<>(null);
    private boolean mQueued;

    /**
     * Creates a viewport observer dispatcher backed by the supplied snapshot source.
     *
     * @param source source queried on the main thread when delivering updates
     */
    public ViewportObservers(final Source source) {
        mSource = source;
    }

    /**
     * Returns an immutable viewport snapshot, reusing {@code previous} when all fields match.
     *
     * @param previous previously captured snapshot to reuse if unchanged
     * @param first first visible adapter position, or {@code -1} when empty
     * @param last last visible adapter position, or {@code -1} when empty
     * @param firstEdge physical leading edge of the first visible item relative to padding
     * @param count total adapter item count
     * @param width padded viewport width in pixels
     * @param height padded viewport height in pixels
     * @param offset signed scroll offset in pixels, or {@link
     *     AbstractAdapterView#UNKNOWN_SCROLL_OFFSET}
     * @param vertical {@code true} for vertical scrolling, {@code false} for horizontal
     * @param motion current scroll state
     * @return {@code previous} if unchanged, or a new {@link ViewportState}
     */
    public static ViewportState capture(
            final ViewportState previous,
            final int first,
            final int last,
            final int firstEdge,
            final int count,
            final int width,
            final int height,
            final long offset,
            final boolean vertical,
            final ScrollState motion) {
        return ViewportState.capture(
                previous, first, last, firstEdge, count, width, height, offset, vertical, motion);
    }

    /**
     * Registers an observer and schedules delivery for the current host if not already present.
     *
     * @param host collection host view passed to callbacks
     * @param observer listener to register, ignored when {@code null} or already registered
     */
    public void add(final View host, final OnViewportChangedListener observer) {
        if (observer == null) return;
        for (final Entry entry : mEntries) if (entry.mObserver == observer) return;
        mEntries = Arrays.copyOf(mEntries, mEntries.length + 1);
        mEntries[mEntries.length - 1] = new Entry(observer);
        changed(host);
    }

    /**
     * Unregisters an observer and cancels pending delivery when no observers remain.
     *
     * @param observer listener to remove
     */
    public void remove(final OnViewportChangedListener observer) {
        for (int i = 0; i < mEntries.length; i++) {
            final Entry entry = mEntries[i];
            if (entry.mObserver != observer) continue;
            entry.mActive = false;
            final Entry[] remaining = Arrays.copyOf(mEntries, mEntries.length - 1);
            System.arraycopy(mEntries, i + 1, remaining, i, remaining.length - i);
            mEntries = remaining;
            if (remaining.length == 0 && mQueued) {
                mQueued = false;
                mMain.removeCallbacks(this);
            }
            return;
        }
    }

    /**
     * Marks the viewport dirty for {@code host} and coalesces delivery onto the main looper.
     *
     * @param host collection host view whose viewport changed
     */
    public void changed(final View host) {
        if (mEntries.length == 0 || host == null) return;
        if (mHost.get() != host) {
            mHost = new WeakReference<>(host);
            for (final Entry entry : mEntries) entry.mLast = null;
        }
        if (mQueued) return;
        mQueued = true;
        mMain.post(this);
    }

    @Override
    public void run() {
        mQueued = false;
        final View host = mHost.get();
        if (host == null) return;
        final ViewportState state = mSource.getViewportState();
        final Entry[] entries = mEntries;
        for (final Entry entry : entries) {
            if (!entry.mActive || state.equals(entry.mLast)) continue;
            entry.mLast = state;
            entry.mObserver.onViewportChanged(host, state);
            if (mHost.get() != host) return;
        }
    }

    private static final class Entry {
        private final OnViewportChangedListener mObserver;
        private boolean mActive = true;
        private ViewportState mLast;

        Entry(final OnViewportChangedListener observer) {
            mObserver = observer;
        }
    }
}
