// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

import android.app.Activity;
import android.content.Context;
import android.os.Looper;
import android.view.ContextThemeWrapper;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import androidx.annotation.NonNull;
import androidx.test.core.app.ApplicationProvider;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import mobi.parchment.widget.adapterview.listview.ListView;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.Shadows;

@RunWith(RobolectricTestRunner.class)
public final class AsyncPoolWarmerTest {
    private static final int SPEC = View.MeasureSpec.makeMeasureSpec(64, View.MeasureSpec.EXACTLY);
    private final Context mContext = ApplicationProvider.getApplicationContext();

    @Test
    public void warmingSharedRowPoolCreatesOffMainAndSupportsContextThemeWrapperKeyedByHost() {
        final ManualBackgroundExecutor executor = new ManualBackgroundExecutor();
        final SharedRowPool pool = new SharedRowPool(4);
        final List<Context> seenContexts = Collections.synchronizedList(new ArrayList<>());
        final List<Thread> workerThreads = Collections.synchronizedList(new ArrayList<>());
        final List<LifecycleView> createdViews = Collections.synchronizedList(new ArrayList<>());

        try (final AsyncPoolWarmer warmer =
                new AsyncPoolWarmer(mContext, android.R.style.Theme_Material, executor)) {
            warmer.warm(
                    pool,
                    (context, parent, viewType) -> {
                        assertThat(parent).isNull();
                        assertThat(viewType).isEqualTo(2);
                        seenContexts.add(context);
                        workerThreads.add(Thread.currentThread());
                        final LifecycleView row = new LifecycleView(context);
                        createdViews.add(row);
                        return row;
                    },
                    2,
                    3);
            executor.drainAllOnBackgroundThread();
            // Views are not yet in pool until main looper delivers them.
            assertThat(pool.take(mContext)).isNull();
            Shadows.shadowOf(Looper.getMainLooper()).idle();
        }

        assertThat(createdViews).hasSize(3);
        for (final Thread thread : workerThreads) {
            assertThat(thread).isNotSameAs(Thread.currentThread());
        }
        for (final Context creationCtx : seenContexts) {
            assertThat(creationCtx).isInstanceOf(ContextThemeWrapper.class);
            assertThat(((ContextThemeWrapper) creationCtx).getBaseContext()).isSameAs(mContext);
        }

        // SharedRowPool.take(mContext) matches by host Context reference identity!
        final List<View> taken = new ArrayList<>();
        for (int index = 0; index < 3; index++) {
            final View row = pool.take(mContext);
            assertThat(row).isNotNull();
            taken.add(row);
        }
        assertThat(taken).containsExactlyInAnyOrderElementsOf(createdViews);
        assertThat(pool.take(mContext)).isNull();
        pool.close();
    }

    @Test
    public void warmingAdapterViewHostPopulatesScrapAndReusesWarmedViewsWithZeroExtraCreates() {
        final Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        final ListView<FactoryAdapter> list = new ListView<>(activity);
        final FactoryAdapter adapter = new FactoryAdapter();
        list.setAdapter(adapter);
        activity.setContentView(list, new FrameLayout.LayoutParams(200, 200));
        Shadows.shadowOf(Looper.getMainLooper()).idle();

        final int createsBeforeWarm = adapter.mFactoryCreates.get();
        final int viewsBeforeWarm = adapter.mCreatedViews.size();
        final ManualBackgroundExecutor executor = new ManualBackgroundExecutor();
        try (final AsyncPoolWarmer warmer = new AsyncPoolWarmer(activity, executor)) {
            warmer.warm(list, 0, 3);
            executor.drainAllOnBackgroundThread();
            Shadows.shadowOf(Looper.getMainLooper()).idle();
        }

        assertThat(adapter.mFactoryCreates.get()).isEqualTo(createsBeforeWarm + 3);
        final List<LifecycleView> warmedViews =
                new ArrayList<>(
                        adapter.mCreatedViews.subList(
                                viewsBeforeWarm, adapter.mCreatedViews.size()));
        assertThat(warmedViews).hasSize(3);
        final AdapterViewManager recycler = list.sceneLayout().getAdapterViewManager();
        for (int position = 5; position < 8; position++) {
            final View view = recycler.getView(list, position, SPEC, SPEC);
            assertThat(view).isIn(warmedViews);
        }
        // All 3 came straight from warmed scrap with 0 additional createView() calls!
        assertThat(adapter.mFactoryCreates.get()).isEqualTo(createsBeforeWarm + 3);

        // Non-TypedViewFactory adapter throws IllegalStateException.
        final ListView<PlainAdapter> plainList = new ListView<>(activity);
        plainList.setAdapter(new PlainAdapter());
        try (final AsyncPoolWarmer warmer = new AsyncPoolWarmer(activity, executor)) {
            assertThatIllegalStateException().isThrownBy(() -> warmer.warm(plainList, 0, 2));
        }
    }

    @Test
    public void cancelReleasesUndeliveredViewsOnMainWithoutUnbindAndWarmerStaysReusable() {
        final ManualBackgroundExecutor executor = new ManualBackgroundExecutor();
        final SharedRowPool pool = new SharedRowPool(4);
        final List<LifecycleView> batch1 = Collections.synchronizedList(new ArrayList<>());
        final List<LifecycleView> batch2 = Collections.synchronizedList(new ArrayList<>());

        try (final AsyncPoolWarmer warmer = new AsyncPoolWarmer(mContext, executor)) {
            warmer.warm(
                    pool,
                    (ctx, parent, type) -> {
                        final LifecycleView row = new LifecycleView(ctx);
                        batch1.add(row);
                        return row;
                    },
                    0,
                    2);
            executor.drainAllOnBackgroundThread();
            // Cancel BEFORE main looper delivers batch1.
            warmer.cancel();
            Shadows.shadowOf(Looper.getMainLooper()).idle();

            assertThat(batch1).hasSize(2);
            for (final LifecycleView row : batch1) {
                assertThat(row.mEvents).containsExactly("release");
                assertThat(row.mReleaseThread).isSameAs(Thread.currentThread());
            }
            assertThat(pool.take(mContext)).isNull();

            // Warmer remains reusable after cancel().
            warmer.warm(
                    pool,
                    (ctx, parent, type) -> {
                        final LifecycleView row = new LifecycleView(ctx);
                        batch2.add(row);
                        return row;
                    },
                    0,
                    2);
            executor.drainAllOnBackgroundThread();
            Shadows.shadowOf(Looper.getMainLooper()).idle();
        }

        assertThat(batch2).hasSize(2);
        assertThat(pool.take(mContext)).isIn(batch2);
        assertThat(pool.take(mContext)).isIn(batch2);
        for (final LifecycleView row : batch2) {
            assertThat(row.mEvents).isEmpty();
        }
        pool.close();
    }

    @Test
    public void closeReleasesUndeliveredViewsOnMainAndIgnoresSubsequentWarmCalls() {
        final ManualBackgroundExecutor executor = new ManualBackgroundExecutor();
        final SharedRowPool pool = new SharedRowPool(4);
        final List<LifecycleView> created = Collections.synchronizedList(new ArrayList<>());

        final AsyncPoolWarmer warmer = new AsyncPoolWarmer(mContext, executor);
        warmer.warm(
                pool,
                (ctx, parent, type) -> {
                    final LifecycleView row = new LifecycleView(ctx);
                    created.add(row);
                    return row;
                },
                0,
                2);
        executor.drainAllOnBackgroundThread();
        warmer.close();
        Shadows.shadowOf(Looper.getMainLooper()).idle();

        assertThat(created).hasSize(2);
        for (final LifecycleView row : created) {
            assertThat(row.mEvents).containsExactly("release");
            assertThat(row.mReleaseThread).isSameAs(Thread.currentThread());
        }
        assertThat(pool.take(mContext)).isNull();

        // Subsequent warm calls after close() dispatch zero work.
        warmer.warm(pool, (ctx, parent, type) -> new LifecycleView(ctx), 0, 2);
        assertThat(executor.mQueue).isEmpty();
        pool.close();
    }

    @Test
    public void adapterSwapAndHostDetachRejectStaleWarmedViewsAndReleaseWithoutUnbind() {
        // 1. Adapter swap (swapGeneration mismatch).
        final Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        final FrameLayout root = new FrameLayout(activity);
        activity.setContentView(root);
        final ListView<FactoryAdapter> list = new ListView<>(activity);
        final FactoryAdapter adapterA = new FactoryAdapter();
        list.setAdapter(adapterA);
        root.addView(list, new FrameLayout.LayoutParams(200, 200));

        final ManualBackgroundExecutor executor = new ManualBackgroundExecutor();
        try (final AsyncPoolWarmer warmer = new AsyncPoolWarmer(activity, executor)) {
            warmer.warm(list, 0, 2);
            executor.drainAllOnBackgroundThread();

            // Swap adapter BEFORE main looper delivers warmed views for adapterA.
            final FactoryAdapter adapterB = new FactoryAdapter();
            list.setAdapter(adapterB);
            Shadows.shadowOf(Looper.getMainLooper()).idle();

            assertThat(adapterA.mCreatedViews).hasSize(2);
            for (final LifecycleView row : adapterA.mCreatedViews) {
                assertThat(row.mEvents).containsExactly("release");
                assertThat(row.mReleaseThread).isSameAs(Thread.currentThread());
            }
            // Adapter B must not receive adapter A's warmed views.
            final View fromB =
                    list.sceneLayout().getAdapterViewManager().getView(list, 0, SPEC, SPEC);
            assertThat(fromB).isNotIn(adapterA.mCreatedViews);

            // 2. Host detach while warming is in flight / pending delivery.
            warmer.warm(list, 0, 2);
            executor.drainAllOnBackgroundThread();
            root.removeView(list);
            Shadows.shadowOf(Looper.getMainLooper()).idle();

            assertThat(adapterB.mCreatedViews).hasSizeGreaterThanOrEqualTo(3);
            final LifecycleView detached1 =
                    adapterB.mCreatedViews.get(adapterB.mCreatedViews.size() - 2);
            final LifecycleView detached2 =
                    adapterB.mCreatedViews.get(adapterB.mCreatedViews.size() - 1);
            assertThat(detached1.mEvents).containsExactly("release");
            assertThat(detached2.mEvents).containsExactly("release");
            assertThat(detached1.mReleaseThread).isSameAs(Thread.currentThread());
            assertThat(detached2.mReleaseThread).isSameAs(Thread.currentThread());
        }
    }

    @Test
    public void poolOverflowClosedPoolAndWorkerRuntimeExceptionAreHandledSafely() {
        final ManualBackgroundExecutor executor = new ManualBackgroundExecutor();
        final SharedRowPool pool = new SharedRowPool(2);
        final List<LifecycleView> firstBatch = Collections.synchronizedList(new ArrayList<>());
        final List<LifecycleView> secondBatch = Collections.synchronizedList(new ArrayList<>());

        try (final AsyncPoolWarmer warmer = new AsyncPoolWarmer(mContext, executor)) {
            // Requesting 5 into capacity-2 pool caps creation to 2.
            warmer.warm(
                    pool,
                    (ctx, parent, type) -> {
                        final LifecycleView row = new LifecycleView(ctx);
                        firstBatch.add(row);
                        return row;
                    },
                    0,
                    5);
            // Second overlapping warm before delivery causes overflow on arrival.
            warmer.warm(
                    pool,
                    (ctx, parent, type) -> {
                        final LifecycleView row = new LifecycleView(ctx);
                        secondBatch.add(row);
                        return row;
                    },
                    0,
                    2);
            executor.drainAllOnBackgroundThread();
            Shadows.shadowOf(Looper.getMainLooper()).idle();

            assertThat(firstBatch).hasSize(2);
            assertThat(secondBatch).hasSize(2);
            for (final LifecycleView row : firstBatch) {
                assertThat(row.mEvents).isEmpty();
            }
            for (final LifecycleView overflow : secondBatch) {
                assertThat(overflow.mEvents).containsExactly("release");
                assertThat(overflow.mReleaseThread).isSameAs(Thread.currentThread());
            }

            // Worker RuntimeException aborts remaining count cleanly without crashing worker;
            // earlier created view in the same batch still delivers cleanly!
            pool.clear();
            final AtomicInteger attempts = new AtomicInteger();
            final List<LifecycleView> partial = Collections.synchronizedList(new ArrayList<>());
            warmer.warm(
                    pool,
                    (ctx, parent, type) -> {
                        if (attempts.incrementAndGet() == 2) {
                            throw new IllegalStateException("inflation failed off-thread");
                        }
                        final LifecycleView row = new LifecycleView(ctx);
                        partial.add(row);
                        return row;
                    },
                    0,
                    2);
            executor.drainAllOnBackgroundThread();
            Shadows.shadowOf(Looper.getMainLooper()).idle();

            assertThat(attempts.get()).isEqualTo(2);
            assertThat(partial).hasSize(1);
            assertThat(pool.take(mContext)).isSameAs(partial.get(0));
            assertThat(pool.take(mContext)).isNull();

            // Closed pool rejects future warm without dispatching work.
            pool.close();
            warmer.warm(pool, (ctx, parent, type) -> new LifecycleView(ctx), 0, 2);
            assertThat(executor.mQueue).isEmpty();
        }
    }

    @Test
    public void defaultConstructorUsesLazyPrefetchExecutorAndDeliversToMainLooper()
            throws Exception {
        final SharedRowPool pool = new SharedRowPool(2);
        final CountDownLatch created = new CountDownLatch(1);
        final AtomicReference<Thread> workerThread = new AtomicReference<>();

        try (final AsyncPoolWarmer warmer = new AsyncPoolWarmer(mContext)) {
            warmer.warm(
                    pool,
                    (ctx, parent, type) -> {
                        workerThread.set(Thread.currentThread());
                        final LifecycleView view = new LifecycleView(ctx);
                        created.countDown();
                        return view;
                    },
                    0,
                    1);
            assertThat(created.await(5, TimeUnit.SECONDS)).isTrue();
            // Wait briefly for worker to enqueue onto main handler, then pump main looper.
            final long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
            View warmed = null;
            while (warmed == null && System.nanoTime() < deadline) {
                Shadows.shadowOf(Looper.getMainLooper()).idle();
                warmed = pool.take(mContext);
                if (warmed == null) {
                    Thread.sleep(5L);
                }
            }
            assertThat(warmed).isNotNull();
            assertThat(workerThread.get()).isNotSameAs(Thread.currentThread());
            assertThat(workerThread.get().isDaemon()).isTrue();
            assertThat(workerThread.get().getName()).startsWith("parchment-prefetch-");
        } finally {
            pool.close();
        }
    }

    @Test
    public void validationRejectsNullArgsNegativeViewTypeAndNegativeCountAcrossAllOverloads() {
        final ManualBackgroundExecutor executor = new ManualBackgroundExecutor();
        final SharedRowPool pool = new SharedRowPool(4);
        final TypedViewFactory factory = (ctx, parent, type) -> new LifecycleView(ctx);
        final Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        final ListView<FactoryAdapter> host = new ListView<>(activity);
        host.setAdapter(new FactoryAdapter());

        assertThatNullPointerException().isThrownBy(() -> new AsyncPoolWarmer(null));
        assertThatNullPointerException().isThrownBy(() -> new AsyncPoolWarmer(mContext, null));
        assertThatNullPointerException().isThrownBy(() -> new AsyncPoolWarmer(null, 0, executor));

        try (final AsyncPoolWarmer warmer = new AsyncPoolWarmer(mContext, executor)) {
            assertThatNullPointerException()
                    .isThrownBy(() -> warmer.warm((SharedRowPool) null, factory, 0, 1));
            assertThatNullPointerException().isThrownBy(() -> warmer.warm(pool, null, 0, 1));
            assertThatNullPointerException()
                    .isThrownBy(() -> warmer.warm((AbstractAdapterView<?, ?>) null, factory, 0, 1));
            assertThatNullPointerException().isThrownBy(() -> warmer.warm(host, null, 0, 1));
            assertThatNullPointerException()
                    .isThrownBy(() -> warmer.warm((AbstractAdapterView<?, ?>) null, 0, 1));

            assertThatIllegalArgumentException()
                    .isThrownBy(() -> warmer.warm(pool, factory, -1, 1));
            assertThatIllegalArgumentException()
                    .isThrownBy(() -> warmer.warm(host, factory, -1, 1));
            assertThatIllegalArgumentException().isThrownBy(() -> warmer.warm(host, -1, 1));

            assertThatIllegalArgumentException()
                    .isThrownBy(() -> warmer.warm(pool, factory, 0, -1));
            assertThatIllegalArgumentException()
                    .isThrownBy(() -> warmer.warm(host, factory, 0, -1));
            assertThatIllegalArgumentException().isThrownBy(() -> warmer.warm(host, 0, -1));

            // count == 0 is a clean no-op with zero work dispatched.
            warmer.warm(pool, factory, 0, 0);
            warmer.warm(host, factory, 0, 0);
            warmer.warm(host, 0, 0);
            assertThat(executor.mQueue).isEmpty();
        } finally {
            pool.close();
        }
    }

    @Test
    public void nullParentedAttachedAndTransientViewsAreRejectedAndReleasedOnMain() {
        final ManualBackgroundExecutor executor = new ManualBackgroundExecutor();
        final SharedRowPool pool = new SharedRowPool(4);
        final Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        final FrameLayout attachedRoot = new FrameLayout(activity);
        activity.setContentView(attachedRoot);
        final FrameLayout detachedParent = new FrameLayout(mContext);

        final LifecycleView parented = new LifecycleView(mContext);
        detachedParent.addView(parented);
        final LifecycleView attached = new LifecycleView(activity);
        attachedRoot.addView(attached);
        final LifecycleView transientView = new LifecycleView(mContext);
        transientView.setHasTransientState(true);

        // SharedRowPool.offer() itself rejects parented and attached views and calls onRowReleased.
        final LifecycleView directParented = new LifecycleView(mContext);
        detachedParent.addView(directParented);
        assertThat(pool.offer(mContext, directParented)).isFalse();
        assertThat(directParented.mEvents).containsExactly("release");

        try (final AsyncPoolWarmer warmer = new AsyncPoolWarmer(mContext, executor)) {
            final AtomicInteger step = new AtomicInteger();
            warmer.warm(
                    pool,
                    (ctx, parent, type) -> {
                        final int index = step.getAndIncrement();
                        if (index == 0) return parented;
                        if (index == 1) return attached;
                        if (index == 2) return transientView;
                        return null;
                    },
                    0,
                    4);
            executor.drainAllOnBackgroundThread();
            Shadows.shadowOf(Looper.getMainLooper()).idle();
        }

        assertThat(pool.take(mContext)).isNull();
        assertThat(parented.mEvents).containsExactly("release");
        assertThat(attached.mEvents).containsExactly("release");
        assertThat(transientView.mEvents).containsExactly("release");
        assertThat(parented.mReleaseThread).isSameAs(Thread.currentThread());
        assertThat(attached.mReleaseThread).isSameAs(Thread.currentThread());
        assertThat(transientView.mReleaseThread).isSameAs(Thread.currentThread());
        pool.close();
    }

    @Test
    public void singleRefCountedDetachHookAndExecutorFailureCleanupAcrossRepeatedWarms() {
        final Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        final CountingListView host = new CountingListView(activity);
        final FactoryAdapter adapter = new FactoryAdapter();
        host.setAdapter(adapter);
        activity.setContentView(host, new FrameLayout.LayoutParams(200, 200));
        Shadows.shadowOf(Looper.getMainLooper()).idle();

        // 1. Multiple overlapping warms install only ONE OnAttachStateChangeListener and remove it
        // once all requests complete.
        final ManualBackgroundExecutor executor = new ManualBackgroundExecutor();
        try (final AsyncPoolWarmer warmer = new AsyncPoolWarmer(activity, executor)) {
            final int addsBefore = host.mAttachAdds;
            final int removesBefore = host.mAttachRemoves;
            warmer.warm(host, 0, 1);
            warmer.warm(host, 0, 1);
            warmer.warm(host, 0, 1);
            assertThat(host.mAttachAdds - addsBefore).isEqualTo(1);
            assertThat(host.mAttachRemoves - removesBefore).isZero();

            executor.drainAllOnBackgroundThread();
            Shadows.shadowOf(Looper.getMainLooper()).idle();
            assertThat(host.mAttachRemoves - removesBefore).isEqualTo(1);
        }

        // 2. RejectedExecutionException swallows cleanly and releases the detach hook.
        try (final AsyncPoolWarmer rejectingWarmer =
                new AsyncPoolWarmer(
                        activity,
                        command -> {
                            throw new RejectedExecutionException("busy");
                        })) {
            final int addsBefore = host.mAttachAdds;
            final int removesBefore = host.mAttachRemoves;
            rejectingWarmer.warm(host, 0, 1);
            assertThat(host.mAttachAdds - addsBefore).isEqualTo(1);
            assertThat(host.mAttachRemoves - removesBefore).isEqualTo(1);
        }

        // 3. Non-RejectedExecutionException cleans up the detach hook AND rethrows!
        try (final AsyncPoolWarmer throwingWarmer =
                new AsyncPoolWarmer(
                        activity,
                        command -> {
                            throw new IllegalStateException("executor broken");
                        })) {
            final int addsBefore = host.mAttachAdds;
            final int removesBefore = host.mAttachRemoves;
            assertThatIllegalStateException()
                    .isThrownBy(() -> throwingWarmer.warm(host, 0, 1))
                    .withMessage("executor broken");
            assertThat(host.mAttachAdds - addsBefore).isEqualTo(1);
            assertThat(host.mAttachRemoves - removesBefore).isEqualTo(1);
        }
    }

    @Test
    public void concurrentWorkerDoneDrainAndCancelRaceReleasesCleanlyAndSurvivesCallbackThrow()
            throws Exception {
        // 1. Repeated concurrent worker-done + main drain + cancel stress loop.
        final ExecutorService poolExec = Executors.newSingleThreadExecutor();
        try {
            for (int iter = 0; iter < 15; iter++) {
                final SharedRowPool pool = new SharedRowPool(8);
                final List<LifecycleView> produced =
                        Collections.synchronizedList(new ArrayList<>());
                final CountDownLatch started = new CountDownLatch(1);
                try (final AsyncPoolWarmer warmer = new AsyncPoolWarmer(mContext, poolExec)) {
                    warmer.warm(
                            pool,
                            (ctx, parent, type) -> {
                                started.countDown();
                                final LifecycleView row = new LifecycleView(ctx);
                                produced.add(row);
                                return row;
                            },
                            0,
                            6);
                    assertThat(started.await(5, TimeUnit.SECONDS)).isTrue();
                    warmer.cancel();
                    // Wait for background task to finish and pump main looper until settled.
                    final CountDownLatch barrier = new CountDownLatch(1);
                    poolExec.execute(barrier::countDown);
                    assertThat(barrier.await(5, TimeUnit.SECONDS)).isTrue();
                    Shadows.shadowOf(Looper.getMainLooper()).idle();

                    // Any view NOT in the pool must have been released on main without unbind.
                    final List<View> inPool = new ArrayList<>();
                    for (View v = pool.take(mContext); v != null; v = pool.take(mContext)) {
                        inPool.add(v);
                    }
                    assertThat(inPool).isEmpty();
                    for (final LifecycleView row : produced) {
                        assertThat(row.mEvents).containsExactly("release");
                        assertThat(row.mReleaseThread).isSameAs(Thread.currentThread());
                    }
                } finally {
                    pool.close();
                }
            }
        } finally {
            poolExec.shutdownNow();
        }

        // 2. Throwing RowLifecycle.onRowReleased() inside runDrainOnMain() still cleans up
        // remaining views and detaches the host listener via finally!
        final Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        final CountingListView host = new CountingListView(activity);
        host.setAdapter(new FactoryAdapter());
        activity.setContentView(host, new FrameLayout.LayoutParams(200, 200));
        Shadows.shadowOf(Looper.getMainLooper()).idle();

        final ManualBackgroundExecutor manual = new ManualBackgroundExecutor();
        final LifecycleView throwing =
                new LifecycleView(activity) {
                    @Override
                    public void onRowReleased() {
                        super.onRowReleased();
                        throw new IllegalStateException("release boom");
                    }
                };
        final LifecycleView survivor = new LifecycleView(activity);
        try (final AsyncPoolWarmer warmer = new AsyncPoolWarmer(activity, manual)) {
            final int addsBefore = host.mAttachAdds;
            final int removesBefore = host.mAttachRemoves;
            final AtomicInteger idx = new AtomicInteger();
            warmer.warm(
                    host,
                    (ctx, parent, type) -> idx.getAndIncrement() == 0 ? throwing : survivor,
                    0,
                    2);
            manual.drainAllOnBackgroundThread();
            // Swap adapter so both warmed views are rejected -> triggers onRowReleased().
            host.setAdapter(new FactoryAdapter());
            assertThatIllegalStateException()
                    .isThrownBy(() -> Shadows.shadowOf(Looper.getMainLooper()).idle())
                    .withMessage("release boom");
            // Rescheduled drain from finally must release survivor AND remove the detach hook!
            Shadows.shadowOf(Looper.getMainLooper()).idle();
            assertThat(throwing.mEvents).containsExactly("release");
            assertThat(survivor.mEvents).containsExactly("release");
            assertThat(host.mAttachAdds - addsBefore).isEqualTo(1);
            assertThat(host.mAttachRemoves - removesBefore).isEqualTo(1);
        }
    }

    private static final class ManualBackgroundExecutor implements Executor {
        private final ArrayDeque<Runnable> mQueue = new ArrayDeque<>();

        @Override
        public void execute(final Runnable command) {
            mQueue.addLast(command);
        }

        void drainAllOnBackgroundThread() {
            while (!mQueue.isEmpty()) {
                final Runnable task = mQueue.removeFirst();
                final Thread worker = new Thread(task, "warmer-test-worker");
                worker.start();
                try {
                    worker.join(5000L);
                } catch (final InterruptedException interrupted) {
                    throw new AssertionError(interrupted);
                }
                assertThat(worker.isAlive()).isFalse();
            }
        }
    }

    private static class LifecycleView extends View implements RowLifecycle {
        private final List<String> mEvents = new ArrayList<>();
        private Thread mReleaseThread;

        LifecycleView(final Context context) {
            super(context);
        }

        @Override
        public void onRowUnbound() {
            mEvents.add("unbind");
        }

        @Override
        public void onRowReleased() {
            mReleaseThread = Thread.currentThread();
            mEvents.add("release");
        }
    }

    private static final class CountingListView extends ListView<FactoryAdapter> {
        private int mAttachAdds;
        private int mAttachRemoves;

        CountingListView(final Context context) {
            super(context);
        }

        @Override
        public void addOnAttachStateChangeListener(final OnAttachStateChangeListener listener) {
            mAttachAdds++;
            super.addOnAttachStateChangeListener(listener);
        }

        @Override
        public void removeOnAttachStateChangeListener(final OnAttachStateChangeListener listener) {
            mAttachRemoves++;
            super.removeOnAttachStateChangeListener(listener);
        }
    }

    private static final class FactoryAdapter extends BaseAdapter implements TypedViewFactory {
        private final AtomicInteger mFactoryCreates = new AtomicInteger();
        private final List<LifecycleView> mCreatedViews =
                Collections.synchronizedList(new ArrayList<>());

        @Override
        public int getCount() {
            return 10;
        }

        @Override
        public Object getItem(final int position) {
            return position;
        }

        @Override
        public long getItemId(final int position) {
            return position;
        }

        @NonNull
        @Override
        public View createView(
                @NonNull final Context context, final ViewGroup parent, final int viewType) {
            mFactoryCreates.incrementAndGet();
            final LifecycleView view = new LifecycleView(context);
            view.setLayoutParams(new ViewGroup.LayoutParams(64, 64));
            mCreatedViews.add(view);
            return view;
        }

        @Override
        public View getView(final int position, final View convertView, final ViewGroup parent) {
            return convertView != null
                    ? convertView
                    : createView(parent.getContext(), parent, getItemViewType(position));
        }
    }

    private static final class PlainAdapter extends BaseAdapter {
        @Override
        public int getCount() {
            return 5;
        }

        @Override
        public Object getItem(final int position) {
            return position;
        }

        @Override
        public long getItemId(final int position) {
            return position;
        }

        @Override
        public View getView(final int position, final View convertView, final ViewGroup parent) {
            return convertView != null ? convertView : new View(parent.getContext());
        }
    }
}
