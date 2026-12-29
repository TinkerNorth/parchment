// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import android.os.CancellationSignal;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Adapter;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.WeakHashMap;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;

final class ItemPreparations<K, V> {
    private static final int DEFAULT_CAPACITY = 2;
    private static final int MIN_CAPACITY = 2;
    private static final int MAX_CAPACITY = 16;
    private final Source<K, V> mSource;
    private final SectionAdapter mSections;
    private final ArrayList<Job<K, V>> mItems = new ArrayList<>(DEFAULT_CAPACITY);
    private final WeakHashMap<Object, Worker> mWorkers = new WeakHashMap<>();
    private int mCapacity = DEFAULT_CAPACITY;
    private long mRevision;

    ItemPreparations(final ItemContentAdapter<K, V> adapter) {
        this(new Direct<>(adapter), null);
    }

    private ItemPreparations(final Source<K, V> source, final SectionAdapter sections) {
        mSource = source;
        mSections = sections;
    }

    static ItemPreparations<?, ?> forAdapter(final Adapter adapter) {
        if (adapter instanceof SectionAdapter) {
            final SectionAdapter sections = (SectionAdapter) adapter;
            return new ItemPreparations<>(new SectionPreparations(sections), sections);
        }
        if (adapter instanceof ItemContentAdapter)
            return new ItemPreparations<>((ItemContentAdapter<?, ?>) adapter);
        return null;
    }

    // All snapshot access and view binding take place on the host thread. Only the worker
    // chooses an unstarted job under the same lock, then computes outside it.
    boolean readyForView(final int position, final int width, final int height) {
        final long revision = mRevision;
        final Job<K, V> previous = jobAt(position);
        final K key = mSource.key(position, width, height);
        if (!isCurrent(revision, previous)) return false;
        if (key == null) return true;
        if (previous != null) {
            final boolean matches = matches(previous, key, width, height);
            if (!mItems.contains(previous)) return false;
            if (matches) {
                if (previous.mDone) return true;
                final boolean reschedule;
                synchronized (mItems) {
                    reschedule = !previous.mStarted && !previous.mWorker.mScheduled;
                    if (reschedule) previous.mWorker.mScheduled = true;
                }
                if (reschedule && scheduleWorker(previous.mWorker, key)) return true;
                return mItems.contains(previous) && previous.mDone;
            }
        }
        final Job<K, V> job;
        final Job<K, V> discarded;
        final Worker worker = workerFor(key);
        final boolean schedule;
        synchronized (mItems) {
            if (previous != null) {
                mItems.remove(previous);
                discarded = previous;
            } else if (mItems.size() >= mCapacity) {
                discarded = mItems.remove(0);
            } else {
                discarded = null;
            }
            mRevision++;
            job = new Job<>(position, key, width, height, worker);
            mItems.add(job);
            schedule = !worker.mScheduled;
            worker.mScheduled = true;
        }
        if (discarded != null) discarded.mStop.cancel();
        if (schedule && scheduleWorker(worker, key)) return true;
        return mItems.contains(job) && job.mDone;
    }

    private boolean scheduleWorker(final Worker worker, final K key) {
        try {
            mSource.executor(key).execute(worker);
            return false;
        } catch (final RejectedExecutionException unavailable) {
            reject(worker);
            return true;
        } catch (final Throwable failure) {
            reject(worker);
            throw failure;
        }
    }

    View bindIfReady(
            final int position,
            final int width,
            final int height,
            final View convert,
            final ViewGroup parent) {
        final Job<K, V> job = jobAt(position);
        if (job == null || job.mBinding) return null;
        final boolean done = job.mDone;
        if (!done || job.mContent == null) {
            remove(job);
            if (!done) job.mStop.cancel();
            return null;
        }
        job.mBinding = true;
        try {
            final K key = mSource.key(position, width, height);
            if (!mItems.contains(job) || key == null) return null;
            final boolean matches = matches(job, key, width, height);
            if (!matches || !mItems.contains(job)) return null;
            return mSource.bind(position, key, convert, parent, job.mContent, job.mStop);
        } finally {
            remove(job);
        }
    }

    private Worker workerFor(final K key) {
        final Object lane = mSource.lane(key);
        final Worker existing = mWorkers.get(lane);
        if (existing != null) return existing;
        final Worker worker = new Worker(this);
        mWorkers.put(lane, worker);
        return worker;
    }

    private boolean matches(final Job<K, V> job, final K key, final int width, final int height) {
        return job.mWidth == width && job.mHeight == height && mSource.matches(job.mKey, key);
    }

    private void reject(final Worker worker) {
        final ArrayList<Job<K, V>> rejected = new ArrayList<>(mCapacity);
        synchronized (mItems) {
            worker.mScheduled = false;
            for (int index = mItems.size() - 1; index >= 0; index--) {
                if (mItems.get(index).mWorker == worker) rejected.add(mItems.remove(index));
            }
            mRevision++;
        }
        for (final Job<K, V> job : rejected) job.mStop.cancel();
    }

    private boolean isCurrent(final long revision, final Job<K, V> previous) {
        return previous == null ? revision == mRevision : mItems.contains(previous);
    }

    private void remove(final Job<K, V> job) {
        synchronized (mItems) {
            if (mItems.remove(job)) mRevision++;
        }
    }

    void setCapacity(final int capacity) {
        final int clamped = Math.max(MIN_CAPACITY, Math.min(MAX_CAPACITY, capacity));
        ArrayList<Job<K, V>> discarded = null;
        synchronized (mItems) {
            mCapacity = clamped;
            if (mItems.size() > clamped) {
                discarded = new ArrayList<>(mItems.size() - clamped);
                while (mItems.size() > clamped) {
                    discarded.add(mItems.remove(0));
                }
                mRevision++;
            }
        }
        if (discarded != null) {
            for (int index = 0; index < discarded.size(); index++) {
                discarded.get(index).mStop.cancel();
            }
        }
    }

    boolean hasPendingOrReady(final int position) {
        final Job<K, V> job = jobAt(position);
        return job != null && !job.mBinding;
    }

    boolean isReady(final int position) {
        final Job<K, V> job = jobAt(position);
        return job != null && !job.mBinding && job.mDone;
    }

    boolean supportsPosition(final int position) {
        return mSections == null || mSections.supportsItemContentPreparation(position);
    }

    void cancelOutside(
            @androidx.annotation.Nullable final WorkingRangeTracker tracker,
            final int keepFirst,
            final int keepLast,
            final int landingFirst,
            final int landingLast) {
        ArrayList<Job<K, V>> discarded = null;
        synchronized (mItems) {
            for (int index = mItems.size() - 1; index >= 0; index--) {
                final Job<K, V> job = mItems.get(index);
                if (job.mBinding) continue;
                final int pos = job.mPosition;
                final boolean inKeep =
                        tracker != null
                                ? tracker.containsAnyWorkingPosition(pos)
                                : keepFirst >= 0 && pos >= keepFirst && pos <= keepLast;
                final boolean inLanding =
                        landingFirst >= 0
                                && landingLast >= landingFirst
                                && pos >= landingFirst
                                && pos <= landingLast;
                if (!inKeep && !inLanding) {
                    if (discarded == null) discarded = new ArrayList<>();
                    discarded.add(mItems.remove(index));
                }
            }
            if (discarded != null) {
                mRevision++;
            }
        }
        if (discarded != null) {
            for (int index = discarded.size() - 1; index >= 0; index--) {
                discarded.get(index).mStop.cancel();
            }
        }
    }

    void clear() {
        final ArrayList<Job<K, V>> retired;
        synchronized (mItems) {
            mRevision++;
            if (mItems.isEmpty()) return;
            retired = new ArrayList<>(mItems);
            mItems.clear();
        }
        for (int index = retired.size() - 1; index >= 0; index--) {
            retired.get(index).mStop.cancel();
        }
    }

    private Job<K, V> jobAt(final int position) {
        for (int index = 0; index < mItems.size(); index++) {
            final Job<K, V> job = mItems.get(index);
            if (job.mPosition == position) return job;
        }
        return null;
    }

    private Job<K, V> next(final Worker worker) {
        synchronized (mItems) {
            for (int index = 0; index < mItems.size(); index++) {
                final Job<K, V> job = mItems.get(index);
                if (job.mWorker == worker && !job.mStarted) {
                    job.mStarted = true;
                    return job;
                }
            }
            worker.mScheduled = false;
            return null;
        }
    }

    void drain(final Worker worker) {
        boolean completed = false;
        try {
            final boolean background = Thread.currentThread() != Looper.getMainLooper().getThread();
            for (Job<K, V> job = next(worker); job != null; job = next(worker)) {
                try {
                    if (background && !job.mStop.isCanceled()) {
                        job.mContent = mSource.prepare(job.mKey, job.mStop);
                    }
                } catch (final RuntimeException unavailable) {
                    job.mContent = null;
                } catch (final Throwable failure) {
                    job.mContent = null;
                    throw failure;
                } finally {
                    job.mDone = true;
                }
            }
            completed = true;
        } finally {
            if (!completed) {
                synchronized (mItems) {
                    worker.mScheduled = false;
                }
            }
        }
    }

    private static final class Worker implements Runnable {
        private final WeakReference<ItemPreparations<?, ?>> mOwner;

        boolean mScheduled;

        Worker(final ItemPreparations<?, ?> owner) {
            mOwner = new WeakReference<>(owner);
        }

        @Override
        public void run() {
            final ItemPreparations<?, ?> owner = mOwner.get();
            if (owner != null) owner.drain(this);
        }
    }

    private static final class Job<K, V> {
        final Worker mWorker;
        final int mPosition;
        final K mKey;
        final int mWidth;
        final int mHeight;
        final CancellationSignal mStop = new CancellationSignal();
        boolean mStarted;
        boolean mBinding;
        V mContent;
        volatile boolean mDone;

        Job(
                final int position,
                final K key,
                final int width,
                final int height,
                final Worker worker) {
            mWorker = worker;
            mPosition = position;
            mKey = key;
            mWidth = width;
            mHeight = height;
        }
    }

    interface Source<K, V> {
        K key(int position, int width, int height);

        Object lane(K key);

        Executor executor(K key);

        boolean matches(K previous, K current);

        V prepare(K key, CancellationSignal cancellation);

        View bind(
                int position,
                K key,
                View convert,
                ViewGroup parent,
                V content,
                CancellationSignal cancellation);
    }

    private static final class Direct<K, V> implements Source<K, V> {
        private final ItemContentAdapter<K, V> mAdapter;

        Direct(final ItemContentAdapter<K, V> adapter) {
            mAdapter = adapter;
        }

        @Override
        public K key(final int position, final int width, final int height) {
            return mAdapter.getItemPreparationKey(position, width, height);
        }

        @Override
        public Object lane(final K key) {
            return this;
        }

        @Override
        public Executor executor(final K key) {
            return mAdapter.getItemPreparationExecutor();
        }

        @Override
        public boolean matches(final K previous, final K current) {
            return previous.equals(current);
        }

        @Override
        public V prepare(final K key, final CancellationSignal cancellation) {
            return mAdapter.prepareItemContent(key, cancellation);
        }

        @Override
        public View bind(
                final int position,
                final K key,
                final View convert,
                final ViewGroup parent,
                final V content,
                final CancellationSignal cancellation) {
            return mAdapter.bindPreparedItem(position, convert, parent, content);
        }
    }
}
