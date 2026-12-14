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
    /** Provider supplying the host's latest committed {@link ViewportState}. */
    public interface Source {
        /**
         * Captures the current committed viewport snapshot.
         *
         * @return immutable viewport state
         */
        ViewportState getViewportState();
    }

    private final Source mSource;
    private final Handler mMain = new Handler(Looper.getMainLooper());
    private Entry[] mEntries = {};
    private WeakReference<View> mHost = new WeakReference<>(null);
    private boolean mQueued;

    /**
     * Creates a viewport observer dispatcher backed by {@code source}.
     *
     * @param source provider of committed viewport snapshots
     */
    public ViewportObservers(final Source source) {
        mSource = source;
    }

    /**
     * Registers a viewport observer and queues an initial notification when attached to {@code
     * host}.
     *
     * @param host current collection host view, or {@code null}
     * @param observer listener to register
     */
    public void add(final View host, final OnViewportChangedListener observer) {
        if (observer == null) return;
        for (final Entry entry : mEntries) if (entry.mObserver == observer) return;
        mEntries = Arrays.copyOf(mEntries, mEntries.length + 1);
        mEntries[mEntries.length - 1] = new Entry(observer);
        changed(host);
    }

    /**
     * Unregisters a previously registered viewport observer.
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
     * Schedules asynchronous delivery of the current viewport snapshot on the main looper.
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
