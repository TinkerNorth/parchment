// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.view.ContextThemeWrapper;
import android.view.View;
import android.widget.Adapter;
import androidx.annotation.MainThread;
import androidx.annotation.NonNull;
import java.lang.ref.WeakReference;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.WeakHashMap;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Off-thread donor pre-warmer that constructs unbound item views in the background and delivers
 * them on the main thread into a {@link SharedRowPool} or an {@link AbstractAdapterView}'s scrap
 * pool.
 *
 * <p>Worker tasks hold only weak references to the host {@link Context}, {@link SharedRowPool}, and
 * {@link AbstractAdapterView}. Views that arrive after cancellation, shutdown, adapter replacement,
 * host detachment, or pool overflow are never bound and are released on the main thread via {@link
 * RowLifecycle#onRowReleased()}.
 */
public final class AsyncPoolWarmer implements AutoCloseable {
    private final WeakReference<Context> mContextRef;
    private final int mThemeResId;
    private final Executor mExecutor;
    private final Handler mMainHandler = new Handler(Looper.getMainLooper());
    private final List<WarmRequest> mActiveRequests = new ArrayList<>();
    private final WeakHashMap<AbstractAdapterView<?, ?>, HostDetachHook> mHostDetachHooks =
            new WeakHashMap<>();
    private boolean mClosed;

    /**
     * Creates a pre-warmer targeting {@code context} using Parchment's lazy background prefetch
     * executor.
     *
     * @param context host context whose identity keys {@link SharedRowPool} donations
     */
    public AsyncPoolWarmer(@NonNull final Context context) {
        this(context, 0, null);
    }

    /**
     * Creates a pre-warmer targeting {@code context} using a caller-supplied background executor.
     *
     * @param context host context whose identity keys {@link SharedRowPool} donations
     * @param executor background executor used to invoke {@link TypedViewFactory#createView}
     */
    public AsyncPoolWarmer(@NonNull final Context context, @NonNull final Executor executor) {
        this(context, 0, Objects.requireNonNull(executor, "executor"));
    }

    /**
     * Creates a pre-warmer targeting {@code context} with an optional theme overlay applied during
     * background view creation.
     *
     * <p>When {@code themeResId} is nonzero, the worker wraps {@code context} in a {@link
     * ContextThemeWrapper} while still keying {@link SharedRowPool} donations by the original
     * {@code context} reference identity.
     *
     * @param context host context whose identity keys {@link SharedRowPool} donations
     * @param themeResId style resource ID wrapped via {@link ContextThemeWrapper}, or {@code 0} for
     *     none
     * @param executor background executor, or {@code null} to use Parchment's lazy background
     *     prefetch executor
     */
    public AsyncPoolWarmer(
            @NonNull final Context context, final int themeResId, final Executor executor) {
        mContextRef = new WeakReference<>(Objects.requireNonNull(context, "context"));
        mThemeResId = themeResId;
        mExecutor = executor;
    }

    /**
     * Asynchronously creates up to {@code count} unbound views for {@code viewType} and offers them
     * to {@code pool} on the main thread.
     *
     * @param pool destination shared row pool
     * @param factory thread-safe view factory invoked off the main thread
     * @param viewType nonnegative item view type passed to {@code factory}
     * @param count nonnegative number of views to warm
     */
    @MainThread
    public void warm(
            @NonNull final SharedRowPool pool,
            @NonNull final TypedViewFactory factory,
            final int viewType,
            final int count) {
        Objects.requireNonNull(pool, "pool");
        Objects.requireNonNull(factory, "factory");
        validateViewType(viewType);
        validateCount(count);
        if (mClosed || count == 0 || mContextRef.get() == null || pool.isClosed()) {
            return;
        }
        final int targetCount = Math.min(count, pool.remainingCapacity());
        if (targetCount <= 0) {
            return;
        }
        dispatch(
                new WarmRequest(
                        this,
                        mContextRef,
                        pool,
                        null,
                        factory,
                        mThemeResId,
                        viewType,
                        targetCount,
                        0,
                        false));
    }

    /**
     * Asynchronously creates up to {@code count} unbound views for {@code viewType} and offers them
     * to {@code host}'s typed scrap pool on the main thread.
     *
     * @param host destination collection view
     * @param factory thread-safe view factory invoked off the main thread
     * @param viewType nonnegative item view type passed to {@code factory}
     * @param count nonnegative number of views to warm
     */
    @MainThread
    public void warm(
            @NonNull final AbstractAdapterView<?, ?> host,
            @NonNull final TypedViewFactory factory,
            final int viewType,
            final int count) {
        Objects.requireNonNull(host, "host");
        Objects.requireNonNull(factory, "factory");
        validateViewType(viewType);
        validateCount(count);
        if (mClosed || count == 0 || mContextRef.get() == null) {
            return;
        }
        final LayoutManager<?> layout = host.sceneLayout();
        if (layout == null || layout.isDetached()) {
            return;
        }
        final AdapterViewManager recycler = layout.getAdapterViewManager();
        if (recycler == null) {
            return;
        }
        final int remaining = recycler.remainingScrapCapacity(viewType);
        if (remaining <= 0) {
            return;
        }
        final int targetCount = Math.min(count, remaining);
        final int swapGeneration = recycler.adapterSwapGeneration();
        final boolean requireAttached = host.isAttachedToWindow();
        final WarmRequest request =
                new WarmRequest(
                        this,
                        mContextRef,
                        null,
                        host,
                        factory,
                        mThemeResId,
                        viewType,
                        targetCount,
                        swapGeneration,
                        requireAttached);
        request.attachDetachHookOnMain(acquireHostDetachHook(host));
        dispatch(request);
    }

    /**
     * Asynchronously creates up to {@code count} unbound views for {@code viewType} using the
     * adapter currently installed on {@code host}.
     *
     * @param host destination collection view whose installed adapter implements {@link
     *     TypedViewFactory}
     * @param viewType nonnegative item view type to construct
     * @param count nonnegative number of views to warm
     * @throws IllegalStateException if {@code host} has no adapter or its adapter does not
     *     implement {@link TypedViewFactory}
     */
    @MainThread
    public void warm(
            @NonNull final AbstractAdapterView<?, ?> host, final int viewType, final int count) {
        Objects.requireNonNull(host, "host");
        validateViewType(viewType);
        validateCount(count);
        final Adapter adapter = host.getAdapter();
        if (!(adapter instanceof TypedViewFactory)) {
            throw new IllegalStateException("Installed adapter must implement TypedViewFactory");
        }
        warm(host, (TypedViewFactory) adapter, viewType, count);
    }

    /**
     * Cancels all queued and in-flight warming requests and releases any undelivered views on the
     * main thread. The warmer remains reusable for subsequent {@code warm(...)} calls.
     */
    @MainThread
    public void cancel() {
        cancelActiveRequests();
    }

    /**
     * Permanently shuts down this warmer, cancels all active requests, and safely releases any
     * undelivered views on the main thread. Subsequent {@code warm(...)} calls are ignored.
     */
    @Override
    @MainThread
    public void close() {
        mClosed = true;
        try {
            cancelActiveRequests();
        } finally {
            clearAllHostDetachHooks();
        }
    }

    private void cancelActiveRequests() {
        if (mActiveRequests.isEmpty()) {
            return;
        }
        final List<WarmRequest> snapshot = new ArrayList<>(mActiveRequests);
        mActiveRequests.clear();
        for (int index = 0; index < snapshot.size(); index++) {
            snapshot.get(index).cancelAndReleasePendingOnMain();
        }
    }

    private HostDetachHook acquireHostDetachHook(final AbstractAdapterView<?, ?> host) {
        HostDetachHook hook = mHostDetachHooks.get(host);
        if (hook == null || !hook.isAttached()) {
            hook = new HostDetachHook(this, host);
            host.addOnAttachStateChangeListener(hook);
            mHostDetachHooks.put(host, hook);
        }
        hook.incrementRef();
        return hook;
    }

    private void removeHostDetachHook(
            final AbstractAdapterView<?, ?> host, final HostDetachHook hook) {
        if (host != null && mHostDetachHooks.get(host) == hook) {
            mHostDetachHooks.remove(host);
        }
    }

    private void clearAllHostDetachHooks() {
        if (mHostDetachHooks.isEmpty()) {
            return;
        }
        final List<HostDetachHook> hooks = new ArrayList<>(mHostDetachHooks.values());
        mHostDetachHooks.clear();
        for (int index = 0; index < hooks.size(); index++) {
            hooks.get(index).forceDetachOnMain();
        }
    }

    private void onHostDetachedOnMain(final View detachedView, final HostDetachHook hook) {
        if (detachedView instanceof AbstractAdapterView<?, ?>) {
            final AbstractAdapterView<?, ?> host = (AbstractAdapterView<?, ?>) detachedView;
            if (mHostDetachHooks.get(host) == hook) {
                mHostDetachHooks.remove(host);
            }
        }
        if (mActiveRequests.isEmpty()) {
            return;
        }
        List<WarmRequest> matching = null;
        for (int index = mActiveRequests.size() - 1; index >= 0; index--) {
            final WarmRequest request = mActiveRequests.get(index);
            if (request.targetsHost(detachedView)) {
                mActiveRequests.remove(index);
                if (matching == null) {
                    matching = new ArrayList<>(2);
                }
                matching.add(request);
            }
        }
        if (matching != null) {
            for (int index = 0; index < matching.size(); index++) {
                matching.get(index).onHostDetachedOnMain();
            }
        }
    }

    private void dispatch(final WarmRequest request) {
        mActiveRequests.add(request);
        final Executor executor =
                mExecutor != null ? mExecutor : PrefetchExecutors.workerExecutor();
        try {
            executor.execute(request);
        } catch (final RejectedExecutionException unavailable) {
            mActiveRequests.remove(request);
            request.cancelAndReleasePendingOnMain();
        } catch (final RuntimeException | Error failure) {
            mActiveRequests.remove(request);
            request.cancelAndReleasePendingOnMain();
            throw failure;
        }
    }

    private void removeActive(final WarmRequest request) {
        mActiveRequests.remove(request);
    }

    private static void validateViewType(final int viewType) {
        if (viewType < 0) {
            throw new IllegalArgumentException("viewType must be >= 0");
        }
    }

    private static void validateCount(final int count) {
        if (count < 0) {
            throw new IllegalArgumentException("Warm count must be nonnegative");
        }
    }

    private static final class WarmRequest implements Runnable {
        private final WeakReference<AsyncPoolWarmer> mWarmerRef;
        private final WeakReference<Context> mContextRef;
        private final WeakReference<SharedRowPool> mPoolRef;
        private final WeakReference<AbstractAdapterView<?, ?>> mHostRef;
        private final Handler mMainHandler;
        private final int mThemeResId;
        private final int mViewType;
        private final int mCount;
        private final int mSwapGeneration;
        private final boolean mRequireAttached;
        private final AtomicBoolean mCancelled = new AtomicBoolean(false);
        private final AtomicBoolean mDrainPosted = new AtomicBoolean(false);
        private final ArrayDeque<View> mPendingViews = new ArrayDeque<>();
        private final Runnable mDrainRunnable = new DrainRunnable(this);
        private volatile TypedViewFactory mFactory;
        private HostDetachHook mDetachHook;
        private volatile boolean mWorkerDone;

        WarmRequest(
                final AsyncPoolWarmer warmer,
                final WeakReference<Context> contextRef,
                final SharedRowPool pool,
                final AbstractAdapterView<?, ?> host,
                final TypedViewFactory factory,
                final int themeResId,
                final int viewType,
                final int count,
                final int swapGeneration,
                final boolean requireAttached) {
            mWarmerRef = new WeakReference<>(warmer);
            mContextRef = contextRef;
            mPoolRef = pool == null ? null : new WeakReference<>(pool);
            mHostRef = host == null ? null : new WeakReference<>(host);
            mMainHandler = warmer.mMainHandler;
            mFactory = factory;
            mThemeResId = themeResId;
            mViewType = viewType;
            mCount = count;
            mSwapGeneration = swapGeneration;
            mRequireAttached = requireAttached;
        }

        void attachDetachHookOnMain(final HostDetachHook hook) {
            mDetachHook = hook;
        }

        boolean targetsHost(final View view) {
            return mHostRef != null && mHostRef.get() == view;
        }

        void detachListenerOnMain() {
            final HostDetachHook hook = mDetachHook;
            if (hook == null) {
                return;
            }
            mDetachHook = null;
            hook.releaseRefOnMain();
        }

        void cancelAndReleasePendingOnMain() {
            mCancelled.set(true);
            mFactory = null;
            detachListenerOnMain();
            drainPendingOnMain();
        }

        void onHostDetachedOnMain() {
            mCancelled.set(true);
            mFactory = null;
            mDetachHook = null;
            drainPendingOnMain();
        }

        @Override
        public void run() {
            final TypedViewFactory factory = mFactory;
            try {
                if (factory == null) {
                    return;
                }
                for (int index = 0; index < mCount; index++) {
                    if (mCancelled.get()) {
                        break;
                    }
                    final Context hostContext = mContextRef.get();
                    if (hostContext == null) {
                        break;
                    }
                    final AbstractAdapterView<?, ?> parent;
                    if (mHostRef != null) {
                        parent = mHostRef.get();
                        if (parent == null) {
                            break;
                        }
                    } else {
                        parent = null;
                        if (mPoolRef == null || mPoolRef.get() == null) {
                            break;
                        }
                    }
                    final Context creationContext =
                            mThemeResId != 0
                                    ? new ContextThemeWrapper(hostContext, mThemeResId)
                                    : hostContext;
                    final View created;
                    try {
                        created = factory.createView(creationContext, parent, mViewType);
                    } catch (final RuntimeException ignored) {
                        break;
                    }
                    if (created == null) {
                        break;
                    }
                    synchronized (mPendingViews) {
                        mPendingViews.addLast(created);
                    }
                    scheduleDrain();
                }
            } finally {
                mFactory = null;
                mWorkerDone = true;
                scheduleDrain();
            }
        }

        private void scheduleDrain() {
            if (mDrainPosted.compareAndSet(false, true)) {
                mMainHandler.post(mDrainRunnable);
            }
        }

        private void runDrainOnMain() {
            boolean completedNormally = false;
            try {
                while (true) {
                    mDrainPosted.set(false);
                    final boolean doneBeforeDrain = mWorkerDone;
                    drainPendingOnMain();
                    final boolean hasMore;
                    synchronized (mPendingViews) {
                        hasMore = !mPendingViews.isEmpty();
                    }
                    if (hasMore) {
                        if (!mDrainPosted.compareAndSet(false, true)) {
                            completedNormally = true;
                            return;
                        }
                        continue;
                    }
                    if (doneBeforeDrain) {
                        detachListenerOnMain();
                        final AsyncPoolWarmer warmer = mWarmerRef.get();
                        if (warmer != null) {
                            warmer.removeActive(this);
                        }
                        completedNormally = true;
                        return;
                    }
                    if (mWorkerDone) {
                        continue;
                    }
                    completedNormally = true;
                    return;
                }
            } finally {
                if (!completedNormally) {
                    final boolean hasMore;
                    synchronized (mPendingViews) {
                        hasMore = !mPendingViews.isEmpty();
                    }
                    if (hasMore) {
                        scheduleDrain();
                    } else if (mWorkerDone) {
                        detachListenerOnMain();
                        final AsyncPoolWarmer warmer = mWarmerRef.get();
                        if (warmer != null) {
                            warmer.removeActive(this);
                        }
                    }
                }
            }
        }

        private void drainPendingOnMain() {
            while (true) {
                final View view;
                synchronized (mPendingViews) {
                    view = mPendingViews.pollFirst();
                }
                if (view == null) {
                    return;
                }
                deliverOrReleaseOnMain(view);
            }
        }

        private void deliverOrReleaseOnMain(final View view) {
            final AsyncPoolWarmer warmer = mWarmerRef.get();
            if (mCancelled.get()
                    || warmer == null
                    || warmer.mClosed
                    || view.getParent() != null
                    || view.isAttachedToWindow()
                    || view.hasTransientState()) {
                SharedRowPool.release(view);
                return;
            }
            final Context targetContext = mContextRef.get();
            if (targetContext == null) {
                SharedRowPool.release(view);
                return;
            }
            if (mPoolRef != null) {
                final SharedRowPool pool = mPoolRef.get();
                if (pool == null || pool.isClosed()) {
                    SharedRowPool.release(view);
                    return;
                }
                pool.offer(targetContext, view);
                return;
            }
            final AbstractAdapterView<?, ?> host = mHostRef == null ? null : mHostRef.get();
            if (host == null || (mRequireAttached && !host.isAttachedToWindow())) {
                SharedRowPool.release(view);
                return;
            }
            final LayoutManager<?> layout = host.sceneLayout();
            if (layout == null || layout.isDetached()) {
                SharedRowPool.release(view);
                return;
            }
            final AdapterViewManager recycler = layout.getAdapterViewManager();
            if (recycler == null) {
                SharedRowPool.release(view);
                return;
            }
            recycler.offerWarmedView(mViewType, view, mSwapGeneration);
        }
    }

    private static final class DrainRunnable implements Runnable {
        private final WarmRequest mRequest;

        private DrainRunnable(final WarmRequest request) {
            mRequest = request;
        }

        @Override
        public void run() {
            mRequest.runDrainOnMain();
        }
    }

    private static final class HostDetachHook implements View.OnAttachStateChangeListener {
        private final WeakReference<AsyncPoolWarmer> mWarmerRef;
        private final WeakReference<AbstractAdapterView<?, ?>> mHostRef;
        private int mRefCount;
        private boolean mAttached = true;

        private HostDetachHook(final AsyncPoolWarmer warmer, final AbstractAdapterView<?, ?> host) {
            mWarmerRef = new WeakReference<>(warmer);
            mHostRef = new WeakReference<>(host);
        }

        boolean isAttached() {
            return mAttached;
        }

        void incrementRef() {
            mRefCount++;
        }

        void releaseRefOnMain() {
            if (mRefCount > 0) {
                mRefCount--;
            }
            if (mRefCount == 0 && mAttached) {
                forceDetachOnMain();
            }
        }

        void forceDetachOnMain() {
            if (!mAttached) {
                return;
            }
            mAttached = false;
            mRefCount = 0;
            final AbstractAdapterView<?, ?> host = mHostRef.get();
            if (host != null) {
                host.removeOnAttachStateChangeListener(this);
                final AsyncPoolWarmer warmer = mWarmerRef.get();
                if (warmer != null) {
                    warmer.removeHostDetachHook(host, this);
                }
            }
        }

        @Override
        public void onViewAttachedToWindow(final View view) {}

        @Override
        public void onViewDetachedFromWindow(final View view) {
            mAttached = false;
            mRefCount = 0;
            view.removeOnAttachStateChangeListener(this);
            final AsyncPoolWarmer warmer = mWarmerRef.get();
            if (warmer != null) {
                warmer.onHostDetachedOnMain(view, this);
            }
        }
    }
}
