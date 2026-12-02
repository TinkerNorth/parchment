// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import android.os.CancellationSignal;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.concurrent.RejectedExecutionException;

final class ItemPreparations<K, V> {
    private static final int CAPACITY = 2;
    private final ItemContentAdapter<K, V> mAdapter;
    private final ArrayList<Job<K, V>> mItems = new ArrayList<>(CAPACITY);
    private final Worker mWorker = new Worker(this);
    private boolean mScheduled;
    private int mGeneration;

    ItemPreparations(final ItemContentAdapter<K, V> adapter) {
        mAdapter = adapter;
    }

    // All snapshot access and view binding take place on the host thread. Only the worker
    // chooses an unstarted job under the same lock, then computes outside it.
    boolean readyForView(final int position, final int width, final int height) {
        final int generation = mGeneration;
        final K key = mAdapter.getItemPreparationKey(position, width, height);
        if (generation != mGeneration) return false;
        if (key == null) return true;
        final Job<K, V> job;
        final Job<K, V> discarded;
        final boolean schedule;
        synchronized (mItems) {
            final int previous = indexOf(position);
            if (previous >= 0) {
                final Job<K, V> cached = mItems.get(previous);
                if (cached.matches(key, width, height)) return cached.mDone;
                discarded = mItems.remove(previous);
            } else if (mItems.size() == CAPACITY) {
                discarded = mItems.remove(0);
            } else {
                discarded = null;
            }
            job = new Job<>(position, key, width, height);
            mItems.add(job);
            schedule = !mScheduled;
            mScheduled = true;
        }
        if (discarded != null) discarded.mStop.cancel();
        if (schedule) {
            try {
                mAdapter.getItemPreparationExecutor().execute(mWorker);
            } catch (final RejectedExecutionException unavailable) {
                synchronized (mItems) {
                    mScheduled = false;
                }
                clear();
                return true;
            }
        }
        return job.mDone;
    }

    View bindIfReady(
            final int position,
            final int width,
            final int height,
            final View convert,
            final ViewGroup parent) {
        final Job<K, V> job;
        synchronized (mItems) {
            final int index = indexOf(position);
            if (index < 0) return null;
            job = mItems.remove(index);
        }
        if (!job.mDone) {
            job.mStop.cancel();
            return null;
        }
        if (job.mContent == null) return null;
        final int generation = mGeneration;
        final K key = mAdapter.getItemPreparationKey(position, width, height);
        if (generation != mGeneration || !job.matches(key, width, height)) return null;
        return mAdapter.bindPreparedItem(position, convert, parent, job.mContent);
    }

    void clear() {
        mGeneration++;
        while (true) {
            final Job<K, V> removed;
            synchronized (mItems) {
                if (mItems.isEmpty()) return;
                removed = mItems.remove(mItems.size() - 1);
            }
            removed.mStop.cancel();
        }
    }

    private int indexOf(final int position) {
        for (int index = 0; index < mItems.size(); index++) {
            if (mItems.get(index).mPosition == position) return index;
        }
        return -1;
    }

    private Job<K, V> next() {
        synchronized (mItems) {
            for (int index = 0; index < mItems.size(); index++) {
                final Job<K, V> job = mItems.get(index);
                if (!job.mStarted) {
                    job.mStarted = true;
                    return job;
                }
            }
            mScheduled = false;
            return null;
        }
    }

    private void drain() {
        final boolean background = Thread.currentThread() != Looper.getMainLooper().getThread();
        for (Job<K, V> job = next(); job != null; job = next()) {
            try {
                if (background && !job.mStop.isCanceled()) {
                    job.mContent = mAdapter.prepareItemContent(job.mKey, job.mStop);
                }
            } catch (final RuntimeException unavailable) {
                job.mContent = null;
            } finally {
                job.mDone = true;
            }
        }
    }

    private static final class Worker implements Runnable {
        private final WeakReference<ItemPreparations<?, ?>> mOwner;

        Worker(final ItemPreparations<?, ?> owner) {
            mOwner = new WeakReference<>(owner);
        }

        @Override
        public void run() {
            final ItemPreparations<?, ?> owner = mOwner.get();
            if (owner != null) owner.drain();
        }
    }

    private static final class Job<K, V> {
        private final int mPosition;
        private final K mKey;
        private final int mWidth;
        private final int mHeight;
        private final CancellationSignal mStop = new CancellationSignal();
        private boolean mStarted;
        private V mContent;
        private volatile boolean mDone;

        Job(final int position, final K key, final int width, final int height) {
            mPosition = position;
            mKey = key;
            mWidth = width;
            mHeight = height;
        }

        private boolean matches(final K key, final int width, final int height) {
            return mWidth == width && mHeight == height && mKey.equals(key);
        }
    }
}
